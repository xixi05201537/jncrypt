package com.aoizz.jncrypt.mybatis;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultContext;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Properties;

/**
 * Jncrypt 的 MyBatis 拦截器。
 *
 * <h3>拦截点选择</h3>
 * <p>只拦截 {@link Executor}，<b>不拦截</b> {@link org.apache.ibatis.executor.statement.StatementHandler}：</p>
 * <ul>
 *   <li>在 Executor 层拿到的是<b>对象</b>，可以按注解与类型安全地处理；</li>
 *   <li>在 StatementHandler 层拿到的是 {@code BoundSql} 与展开后的参数列表，
 *       改动它意味着改动 SQL 与 {@code foreach} 展开结果，动态 SQL、批量、分页都会跟着坏。</li>
 * </ul>
 *
 * <h3>只拦截 4 参数 query</h3>
 * <p>{@code CachingExecutor.query(4 参)} 内部转调 6 参数版本是在真实 target 上直接调用，
 * 不经过代理，因此不会二次脱敏。反之，若同时注册 4 参与 6 参两个签名，
 * 未命中缓存时会各执行一次——这里刻意只注册 4 参版本。</p>
 *
 * <h3>为什么仍要处理缓存命中</h3>
 * <p>拦截点位于 {@code CachingExecutor} 外层，命中一级缓存时返回的是缓存中的对象引用。
 * 所以脱敏必须走写时复制（见 {@link DesensitizeProcessor}），否则会污染缓存。</p>
 */
@Intercepts({
        @Signature(type = Executor.class, method = "update",
                args = {MappedStatement.class, Object.class}),
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class})
})
public class JncryptInterceptor implements Interceptor {

    private static final Logger log = LoggerFactory.getLogger(JncryptInterceptor.class);

    private final CryptoProcessor cryptoProcessor;
    private final DesensitizeProcessor desensitizeProcessor;
    private final StatementFilter statementFilter;
    private final boolean interceptWrite;
    private final boolean desensitizeEnabled;

    /** statementId → 候选实体类型与列映射，避免每次查询都读 resultMap。 */
    private final java.util.concurrent.ConcurrentHashMap<String, CandidateTypes> typeCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    public JncryptInterceptor(CryptoProcessor cryptoProcessor,
                              DesensitizeProcessor desensitizeProcessor,
                              StatementFilter statementFilter,
                              boolean interceptWrite,
                              boolean desensitizeEnabled) {
        this.cryptoProcessor = cryptoProcessor;
        this.desensitizeProcessor = desensitizeProcessor;
        this.statementFilter = statementFilter == null
                ? StatementFilter.ALLOW_ALL : statementFilter;
        this.interceptWrite = interceptWrite;
        this.desensitizeEnabled = desensitizeEnabled;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        if (!"update".equals(invocation.getMethod().getName())) {
            return doQuery(invocation);
        }
        return doUpdate(invocation);
    }

    private Object doUpdate(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        MappedStatement ms = (MappedStatement) args[0];
        Object param = args[1];

        if (!interceptWrite || !statementFilter.allow(ms) || param == null) {
            return invocation.proceed();
        }

        CryptoProcessor.Snapshot snapshot = cryptoProcessor.encryptInPlace(param);

        try {
            return invocation.proceed();
        } finally {
            // 无论成功失败都恢复明文，保证入参对象在调用后仍可继续使用，
            // 同时不影响 MyBatis 把自增主键回填到同一对象
            snapshot.restore();
        }
    }

    private Object doQuery(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        MappedStatement ms = (MappedStatement) args[0];
        Object param = args[1];

        if (!statementFilter.allow(ms)) {
            return invocation.proceed();
        }

        // 查询条件参数：只加密确定性字段。
        // 例如 where search_key = #{key}，库里存的是确定性密文，
        // 必须把明文按同样方式加密后再比对。
        CryptoProcessor.Snapshot paramSnapshot = CryptoProcessor.Snapshot.EMPTY;
        if (param != null) {
            CandidateTypes types = candidateTypes(ms);

            // MyBatis-Plus Wrapper：参数在 ew.paramNameValuePairs 里，
            // 参数名是自动生成的 MPGENVAL1，与字段名无关，
            // 必须先从 Wrapper 的 SQL 片段反推「参数键 → 列名」。
            paramSnapshot = cryptoProcessor.encryptWrapperParams(
                    param, types.types, types.columnToProperty);

            if (paramSnapshot.isEmpty()) {
                paramSnapshot = cryptoProcessor.encryptQueryParameters(
                        param, types.types, types.columnToProperty);
            }
        }

        boolean cursor = "queryCursor".equals(invocation.getMethod().getName());
        Object handler = cursor ? null : args[3];
        Object result;
        try {
            if (handler != null) {
                args[3] = wrapHandler(handler);
            }
            result = invocation.proceed();
        } finally {
            if (handler != null) {
                args[3] = handler;
            }
            paramSnapshot.restore();
        }

        if (handler != null || result == null) {
            return result;
        }
        return cursor ? JncryptCursor.wrap(result, this::processResult) : processResult(result);
    }

    @SuppressWarnings("unchecked")
    private ResultHandler<Object> wrapHandler(Object handler) {
        ResultHandler<Object> delegate = (ResultHandler<Object>) handler;
        return context -> {
            Object row = processResult(context.getResultObject());
            delegate.handleResult(new ResultContext<Object>() {
                @Override public Object getResultObject() { return row; }
                @Override public int getResultCount() { return context.getResultCount(); }
                @Override public boolean isStopped() { return context.isStopped(); }
                @Override public void stop() { context.stop(); }
            });
        };
    }

    private Object processResult(Object result) {
        if (result == null) {
            return null;
        }

        // 结果：先解密、后脱敏。同一字段同时带两个注解时顺序必须是「解密 → 脱敏」
        cryptoProcessor.decryptInPlace(result);
        return desensitizeEnabled ? desensitizeProcessor.desensitize(result) : result;
    }

    /**
     * 从 MappedStatement 的 resultMap 推断候选实体类型与列名映射。
     *
     * <p>用于把 {@code @Param("mobile") String mobile} 这类裸标量参数
     * 关联回实体上的 {@code @Encrypt(query = EQUAL)} 字段。</p>
     *
     * <p>结果按 statementId 缓存，避免每次查询都遍历 resultMap。</p>
     */
    private CandidateTypes candidateTypes(MappedStatement ms) {
        CandidateTypes cached = typeCache.get(ms.getId());
        if (cached != null && cached.complete) {
            return cached;
        }
        java.util.Set<Class<?>> types = new java.util.LinkedHashSet<>();
        java.util.Map<String, String> columnToProperty = new java.util.HashMap<>();

        if (!ms.getResultMaps().isEmpty()) {
            org.apache.ibatis.mapping.ResultMap rm = ms.getResultMaps().get(0);
            if (rm.getType() != null) {
                types.add(rm.getType());
            }
            for (org.apache.ibatis.mapping.ResultMapping m : rm.getResultMappings()) {
                if (m.getColumn() != null && m.getProperty() != null) {
                    columnToProperty.put(m.getColumn().toLowerCase(java.util.Locale.ROOT),
                            m.getProperty());
                }
            }
        }

        // 从原始 SQL 解析「参数名 → 列名」（注解或 XML 静态 SQL 才能拿到 #{} 形态）
        String rawSql = extractRawSql(ms);
        boolean complete = rawSql != null && !rawSql.isEmpty();
        if (complete) {
            java.util.Map<String, String> paramToColumn = ParamColumnBinder.parse(rawSql);
            for (java.util.Map.Entry<String, String> e : paramToColumn.entrySet()) {
                columnToProperty.putIfAbsent(e.getKey(), e.getValue());
            }
        }

        CandidateTypes result = new CandidateTypes(
                java.util.Collections.unmodifiableSet(types),
                java.util.Collections.unmodifiableMap(columnToProperty),
                complete);
        typeCache.put(ms.getId(), result);
        return result;
    }

    /**
     * 取含 {@code #{}} 的原始 SQL。
     *
     * <p>注解 Mapper 的 SQL 存在 {@code SqlSource} 内部，{@code getBoundSql} 会先把
     * {@code #{x}} 换成 {@code ?}，所以这里直接反射取 {@code @Select}/{@code @Insert}
     * 等注解里的原文——只解析一次并缓存，成本可忽略。</p>
     */
    private static String extractRawSql(MappedStatement ms) {
        // 1) 注解 Mapper：反射取注解 value
        String id = ms.getId();
        int dot = id.lastIndexOf('.');
        if (dot > 0) {
            String className = id.substring(0, dot);
            String methodName = id.substring(dot + 1);
            try {
                Class<?> mapperType = Class.forName(className, false,
                        Thread.currentThread().getContextClassLoader());
                for (java.lang.reflect.Method method : mapperType.getDeclaredMethods()) {
                    if (!method.getName().equals(methodName)) {
                        continue;
                    }
                    String sql = annotationSql(method);
                    if (sql != null && !sql.isEmpty()) {
                        return sql;
                    }
                }
            } catch (ClassNotFoundException | LinkageError e) {
                // 忽略，走下一步
            }
        }
        // 2) XML：直接从 SqlSource 拿 boundSql 的 SQL，虽已展开但仍保留列名
        try {
            return ms.getSqlSource().getBoundSql(null).getSql();
        } catch (RuntimeException e) {
            log.debug("无法获取 statement {} 的 SQL 文本", ms.getId());
            return null;
        }
    }

    /** 读取 Mapper 方法上的 SQL 注解。 */
    private static String annotationSql(java.lang.reflect.Method method) {
        org.apache.ibatis.annotations.Select select =
                method.getAnnotation(org.apache.ibatis.annotations.Select.class);
        if (select != null) {
            return join(select.value());
        }
        org.apache.ibatis.annotations.Insert insert =
                method.getAnnotation(org.apache.ibatis.annotations.Insert.class);
        if (insert != null) {
            return join(insert.value());
        }
        org.apache.ibatis.annotations.Update update =
                method.getAnnotation(org.apache.ibatis.annotations.Update.class);
        if (update != null) {
            return join(update.value());
        }
        org.apache.ibatis.annotations.Delete delete =
                method.getAnnotation(org.apache.ibatis.annotations.Delete.class);
        if (delete != null) {
            return join(delete.value());
        }
        return null;
    }

    private static String join(String[] parts) {
        if (parts == null || parts.length == 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(p).append(' ');
        }
        return sb.toString();
    }

    /**
     * 取出 statement 的 SQL 文本；取不到时返回 null。
     *
     * <p>动态 SQL 用 null 参数求值可能失败（如引用了 {@code <if>} 里的属性），
     * 此时放弃解析——参数名与字段名一致的场景本来就不依赖这一步。</p>
     */
    private static String extractSql(MappedStatement ms) {
        try {
            return ms.getSqlSource().getBoundSql(null).getSql();
        } catch (RuntimeException e) {
            log.debug("无法获取 statement {} 的 SQL 文本，参数名映射退化为直接匹配", ms.getId());
            return null;
        }
    }

    /** 某条 statement 的候选实体类型与列名映射。 */
    static final class CandidateTypes {
        final java.util.Set<Class<?>> types;
        /** 参数名（小写）→ 列名，或列名（小写）→ 属性名。两种键都可能存在。 */
        final java.util.Map<String, String> columnToProperty;
        /** 原始 SQL 是否成功获取（决定缓存是否可长期复用）。 */
        final boolean complete;

        CandidateTypes(java.util.Set<Class<?>> types,
                       java.util.Map<String, String> columnToProperty,
                       boolean complete) {
            this.types = types;
            this.columnToProperty = columnToProperty;
            this.complete = complete;
        }
    }

    @Override
    public Object plugin(Object target) {
        return target instanceof Executor
                ? org.apache.ibatis.plugin.Plugin.wrap(target, CURSOR_SUPPORTED ? new CursorAwarePlugin() : this)
                : target;
    }

    private static final boolean CURSOR_SUPPORTED = java.util.Arrays.stream(Executor.class.getMethods())
            .anyMatch(method -> method.getName().equals("queryCursor"));

    @Intercepts({
            @Signature(type = Executor.class, method = "update",
                    args = {MappedStatement.class, Object.class}),
            @Signature(type = Executor.class, method = "query",
                    args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
            @Signature(type = Executor.class, method = "queryCursor",
                    args = {MappedStatement.class, Object.class, RowBounds.class})
    })
    private final class CursorAwarePlugin implements Interceptor {
        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            return JncryptInterceptor.this.intercept(invocation);
        }
    }

    @Override
    public void setProperties(Properties properties) {
        // 通过构造器注入配置，此处空实现
    }
}
