package com.aoizz.jncrypt.core;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.meta.FieldMeta;
import com.aoizz.jncrypt.meta.MetaResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 字段加解密处理器。
 *
 * <p><b>写路径</b>采用「快照—加密—恢复」，而不是深拷贝：</p>
 * <ol>
 *   <li>遍历对象图，记录所有加密字段的明文（String 不可变，快照只存引用，零分配）；</li>
 *   <li>原地写入密文；</li>
 *   <li>{@code proceed()} 执行 SQL；</li>
 *   <li>{@code finally} 恢复明文。</li>
 * </ol>
 *
 * <p>为什么不用深拷贝：MyBatis 的 {@code useGeneratedKeys} 会把自增主键回写到<b>参数对象</b>上。
 * 若传深拷贝进去，主键回填到拷贝，业务拿到的原对象 {@code id} 仍为 null。快照方案既保住了
 * 主键回填，也保住了「保存后继续使用同一引用」的语义。</p>
 *
 * <p><b>读路径</b>直接原地解密：解密是幂等的（已是明文的值不具备密文前缀，会被跳过），
 * 缓存中保存明文正符合「查询即明文」的预期语义。</p>
 */
public class CryptoProcessor {

    private static final Logger log = LoggerFactory.getLogger(CryptoProcessor.class);

    private final MetaResolver resolver;
    private final ObjectGraphWalker walker;
    private final CryptoEngine engine;

    /** 解密失败后置空的字段数。 */
    private final java.util.concurrent.atomic.AtomicLong failedDecryptions =
            new java.util.concurrent.atomic.AtomicLong();

    public CryptoProcessor(MetaResolver resolver, ObjectGraphWalker walker, CryptoEngine engine) {
        this.resolver = resolver;
        this.walker = walker;
        this.engine = engine;
    }

    /**
     * 写前加密：原地替换为密文，返回可恢复的快照。
     *
     * <p>调用方必须在 {@code finally} 中调用 {@link Snapshot#restore()}。</p>
     */
    public Snapshot encryptInPlace(Object root) {
        return encryptInPlace(root, false);
    }

    /**
     * 写前加密。
     *
     * @param deterministicOnly 为 true 时只加密确定性字段（{@code @Encrypt(query = EQUAL)}）。
     *                          查询条件参数必须用这个模式：随机 IV 的密文每次不同，
     *                          拿来比对永远匹配不上。
     */
    public Snapshot encryptInPlace(Object root, boolean deterministicOnly) {
        Snapshot snapshot = new Snapshot();
        if (root == null) {
            return snapshot;
        }
        try {
            walker.walk(root, (owner, field, value) -> {
                if (!field.hasEncrypt()) {
                    return;
                }
                if (deterministicOnly && !isDeterministic(field)) {
                    return;
                }
                String plain = asText(value);
                if (plain == null || plain.isEmpty()) {
                    return;
                }
                // 已是密文则跳过，防止 TypeHandler 与拦截器叠加时二次加密
                if (engine.isCipher(plain)) {
                    return;
                }
                String cipher = engine.encrypt(plain, field.algorithm(), field.queryMode());
                if (plain.equals(cipher)) {
                    return;
                }
                snapshot.record(owner, field, value);
                field.set(owner, cipher);
            });
            return snapshot;
        } catch (RuntimeException failure) {
            snapshot.restore();
            throw failure;
        }
    }

    /** 该字段是否使用确定性加密，因而可用于查询条件。 */
    private static boolean isDeterministic(FieldMeta field) {
        String mode = field.queryMode();
        return mode != null && "EQUAL".equalsIgnoreCase(mode);
    }

    /**
     * 加密查询条件参数。
     *
     * <p>覆盖两种形态：</p>
     * <ol>
     *   <li>参数是实体对象：走对象图遍历，处理其中带 {@code @Encrypt(query = EQUAL)} 的字段；</li>
     *   <li>参数是标量（如 {@code @Param("mobile") String mobile}）：按<b>参数名</b>
     *       匹配实体字段，命中确定性加密字段则加密。</li>
     * </ol>
     *
     * <p>第二种是 Mapper 方法里最常见的写法，若不处理，
     * {@code where mobile = #{mobile}} 会用明文去比对密文，永远查不到。</p>
     *
     * @param param          方法参数（可能是实体、Map、标量）
     * @param candidateTypes 候选实体类型，通常来自 MappedStatement 的 resultMap
     */
    public Snapshot encryptQueryParameters(Object param, java.util.Collection<Class<?>> candidateTypes) {
        return encryptQueryParameters(param, candidateTypes, java.util.Collections.emptyMap());
    }

    /**
     * 加密查询条件参数。
     *
     * @param columnToProperty 列名（小写）→ 属性名。用于把 {@code @Param("key")}
     *                         或 {@code @Param("search_key")} 这类与字段名不同的参数名
     *                         映射回实体属性
     */
    public Snapshot encryptQueryParameters(Object param,
                                           java.util.Collection<Class<?>> candidateTypes,
                                           java.util.Map<String, String> columnToProperty) {
        if (param == null) {
            return Snapshot.EMPTY;
        }
        // 形态 1：实体/集合/嵌套，交给通用遍历
        Snapshot snapshot = encryptInPlace(param, true);
        try {

            // 形态 2：Map 里的裸标量参数，按参数名匹配
            if (!(param instanceof java.util.Map)) {
                return snapshot;
            }
            java.util.Map<?, ?> map = (java.util.Map<?, ?>) param;
            if (candidateTypes == null || candidateTypes.isEmpty()) {
                return snapshot;
            }

            for (java.util.Map.Entry<?, ?> e : map.entrySet()) {
                Object key = e.getKey();
                Object value = e.getValue();
                if (!(key instanceof String) || !(value instanceof CharSequence)) {
                    continue;
                }
                String paramName = (String) key;
                String text = value.toString();
                if (text.isEmpty() || engine.isCipher(text)) {
                    continue;
                }
                FieldMeta field = resolveQueryField(candidateTypes, columnToProperty, paramName);
                if (field == null) {
                    continue;
                }
                String cipher = engine.encrypt(text, field.algorithm(), field.queryMode());
                if (text.equals(cipher)) {
                    continue;
                }
                snapshot.recordNamed(map, paramName, value);
                putRaw(map, paramName, cipher);
            }
            return snapshot;
        } catch (RuntimeException failure) {
            snapshot.restore();
            throw failure;
        }
    }

    /**
     * 把一个参数名解析到确定性加密字段。
     *
     * <p>依次尝试：</p>
     * <ol>
     *   <li>参数名直接等于字段名；</li>
     *   <li>参数名经列名映射得到属性名（{@code key → search_key → searchKey}）；</li>
     *   <li>忽略下划线与大小写后再比对（{@code search_key → searchkey → searchKey}）。</li>
     * </ol>
     */
    private FieldMeta resolveQueryField(java.util.Collection<Class<?>> types,
                                        java.util.Map<String, String> columnToProperty,
                                        String paramName) {
        // 1) 参数名就是字段名
        FieldMeta direct = findDeterministicField(types, paramName);
        if (direct != null) {
            return direct;
        }

        String lower = paramName.toLowerCase(java.util.Locale.ROOT);

        // 2) 经映射表得到「列名」，再按列名归一化匹配字段
        String mapped = columnToProperty == null ? null : columnToProperty.get(lower);
        String column = mapped != null ? mapped : null;

        // 3) 参数名本身可能就是列名（如 @Param("search_key")）
        String[] candidates = column != null ? new String[]{column} : new String[]{paramName};

        for (String candidate : candidates) {
            FieldMeta byColumn = findFieldByColumn(types, candidate);
            if (byColumn != null) {
                return byColumn;
            }
        }

        // 4) 最后兜底：忽略下划线与大小写直接比对字段名
        String normalized = paramName.replace("_", "");
        for (Class<?> type : types) {
            com.aoizz.jncrypt.meta.EntityMeta meta = resolver.resolve(type);
            if (meta == null || meta.isEmpty()) {
                continue;
            }
            for (FieldMeta f : meta.fields()) {
                if (f.hasEncrypt() && isDeterministic(f)
                        && f.name().replace("_", "").equalsIgnoreCase(normalized)) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * 按列名找字段：把列名与字段名都归一化（去下划线、转小写）后比对。
     *
     * <p>{@code search_key} 与 {@code searchKey} 归一化后都是 {@code searchkey}，
     * 因此可以匹配。</p>
     */
    private FieldMeta findFieldByColumn(java.util.Collection<Class<?>> types, String column) {
        String normalizedColumn = column.replace("_", "").toLowerCase(java.util.Locale.ROOT);
        for (Class<?> type : types) {
            com.aoizz.jncrypt.meta.EntityMeta meta = resolver.resolve(type);
            if (meta == null || meta.isEmpty()) {
                continue;
            }
            for (FieldMeta f : meta.fields()) {
                if (!f.hasEncrypt() || !isDeterministic(f)) {
                    continue;
                }
                if (f.name().replace("_", "").toLowerCase(java.util.Locale.ROOT)
                        .equals(normalizedColumn)) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * 处理 MyBatis-Plus Wrapper 里的查询条件参数。
     *
     * <p>MP 把参数放在 {@code Wrapper.paramNameValuePairs} 中，键是自动生成的
     * {@code MPGENVAL1}；SQL 里的列名则写在 {@code getSqlSegment()} 返回的片段中。
     * 这里从片段反推「参数键 → 列名」，再按列名匹配实体字段，
     * 把值替换成确定性密文。</p>
     *
     * <p>参数对象通常是 {@code MapperMethod.ParamMap{et=实体, ew=Wrapper}}，
     * 因此需要先找到其中的 Wrapper。找不到时返回空快照，由调用方走普通路径。</p>
     *
     * @return 可恢复的快照；未处理任何字段时为空快照
     */
    public Snapshot encryptWrapperParams(Object param,
                                         java.util.Collection<Class<?>> candidateTypes,
                                         java.util.Map<String, String> columnToProperty) {
        if (!(param instanceof java.util.Map)) {
            return Snapshot.EMPTY;
        }
        java.util.Map<?, ?> paramMap = (java.util.Map<?, ?>) param;

        Object wrapper = null;
        for (java.util.Map.Entry<?, ?> e : paramMap.entrySet()) {
            if (com.aoizz.jncrypt.mybatis.MybatisPlusWrapperSupport.isWrapper(e.getValue())) {
                wrapper = e.getValue();
                break;
            }
        }
        if (wrapper == null) {
            return Snapshot.EMPTY;
        }

        Snapshot snapshot = new Snapshot();

        try {
            // 形态 A：new QueryWrapper<>(entity) —— MP 在 getSqlSegment 之后
            // 才根据 entity 动态生成条件，pairs 为空，必须直接改实体字段值。
            Object wrapperEntity = com.aoizz.jncrypt.mybatis.MybatisPlusWrapperSupport.entity(wrapper);
            if (wrapperEntity != null) {
                Snapshot entitySnapshot = encryptInPlace(wrapperEntity, true);
                snapshot.mergeFrom(entitySnapshot);
            }

            java.util.Map<String, String> keyToColumn =
                    com.aoizz.jncrypt.mybatis.MybatisPlusWrapperSupport.paramKeyToColumn(wrapper);
            if (keyToColumn.isEmpty()) {
                return snapshot;
            }

            java.util.Map<String, Object> pairs =
                    com.aoizz.jncrypt.mybatis.MybatisPlusWrapperSupport.paramNameValuePairs(wrapper);
            if (pairs == null || pairs.isEmpty()) {
                return snapshot;
            }

            for (java.util.Map.Entry<String, String> entry : keyToColumn.entrySet()) {
                String paramKey = entry.getKey();
                String column = entry.getValue();

                Object current = pairs.get(paramKey);
                if (!(current instanceof CharSequence)) {
                    continue;
                }
                String text = current.toString();
                if (text.isEmpty() || engine.isCipher(text)) {
                    continue;
                }

                FieldMeta field = resolveQueryField(candidateTypes, columnToProperty, column);
                if (field == null) {
                    // 列名反查不到字段时，再试参数键本身（某些 MP 版本会把属性名当键）
                    field = resolveQueryField(candidateTypes, columnToProperty, paramKey);
                }
                if (field == null) {
                    continue;
                }

                String cipher = engine.encrypt(text, field.algorithm(), field.queryMode());
                if (text.equals(cipher)) {
                    continue;
                }
                snapshot.recordNamed(pairs, paramKey, current);
                pairs.put(paramKey, cipher);
            }
            return snapshot;
        } catch (RuntimeException failure) {
            snapshot.restore();
            throw failure;
        }
    }

    /** 在候选类型里按字段名查找确定性加密字段。 */
    private FieldMeta findDeterministicField(java.util.Collection<Class<?>> types, String fieldName) {
        for (Class<?> type : types) {
            com.aoizz.jncrypt.meta.EntityMeta meta = resolver.resolve(type);
            if (meta == null || meta.isEmpty()) {
                continue;
            }
            for (FieldMeta f : meta.fields()) {
                if (f.hasEncrypt() && isDeterministic(f) && f.name().equals(fieldName)) {
                    return f;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void putRaw(java.util.Map<?, ?> map, String key, Object value) {
        ((java.util.Map<Object, Object>) map).put(key, value);
    }

    /**
     * 写后解密：把查询结果中的密文原地替换为明文。
     *
     * <p>解密失败的处理原则：<b>绝不把原始密文交给业务层</b>。</p>
     *
     * <p>如果失败后返回原密文，上层很可能把它当作正常值继续处理——例如同时带
     * {@code @Desensitize} 的字段会把 {@code ENC$1$SM4CBC$...} 当作明文再脱敏，
     * 得到一个既不是明文也不是完整密文的四不像值。业务排查时看到这种值，
     * 很难判断是数据损坏、密钥错误还是组件缺陷。</p>
     *
     * <p>因此这里统一置为 {@code null}，并记录明确的告警。业务层拿到 null
     * 能立刻意识到「该字段不可用」，配合失败计数指标可以快速定位到密钥问题。</p>
     */
    public void decryptInPlace(Object root) {
        if (root == null) {
            return;
        }
        walker.walk(root, (owner, field, value) -> {
            if (!field.hasEncrypt()) {
                return;
            }
            String text = asText(value);
            if (text == null || text.isEmpty()) {
                return;
            }
            // 非密文：历史明文数据，原样保留以支持渐进迁移
            if (!engine.isCipher(text)) {
                return;
            }
            String plain = engine.decrypt(text);
            if (plain == null) {
                // 失败策略为 NULL，引擎已返回 null
                field.set(owner, null);
                return;
            }
            if (plain.equals(text)) {
                // 引擎按 RETURN_ORIGINAL 返回了原密文——说明解密失败。
                // 不把密文暴露给业务层，置 null。
                failedDecryptions.incrementAndGet();
                log.error("字段 {} 解密失败，已置为 null 以避免密文泄漏到业务层。"
                                + "请检查密钥版本与密钥内容是否匹配",
                        field,
                        field.name());
                field.set(owner, null);
                return;
            }
            Object restored = convert(plain, field.type());
            if (restored != null) {
                field.set(owner, restored);
            }
        });
    }

    /** 解密失败后置空的字段数，供监控接入。 */
    public long failedDecryptions() {
        return failedDecryptions.get();
    }

    /**
     * 转换解密结果回字段类型。
     *
     * <p>非 String 类型目前只支持原样回写 String 值；数字等类型加密后形态已改变，
     * 解密得到文本后需要按目标类型解析，解析失败则跳过（保留密文，交由业务判断）。</p>
     */
    private static Object convert(String plain, Class<?> type) {
        if (type == String.class || type == CharSequence.class || type == Object.class) {
            return plain;
        }
        try {
            if (type == Long.class) {
                return Long.valueOf(plain);
            }
            if (type == Integer.class) {
                return Integer.valueOf(plain);
            }
            if (type == Short.class) {
                return Short.valueOf(plain);
            }
            if (type == Byte.class) {
                return Byte.valueOf(plain);
            }
            if (type == Double.class) {
                return Double.valueOf(plain);
            }
            if (type == Float.class) {
                return Float.valueOf(plain);
            }
            if (type == Boolean.class) {
                return Boolean.valueOf(plain);
            }
            if (type == java.math.BigDecimal.class) {
                return new java.math.BigDecimal(plain);
            }
            if (type == java.math.BigInteger.class) {
                return new java.math.BigInteger(plain);
            }
        } catch (NumberFormatException e) {
            log.warn("解密结果无法转换为 {}，保留原值：{}", type.getSimpleName(), plain);
            return null;
        }
        return null;
    }

    /** 取可加密的文本值。 */
    private static String asText(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof CharSequence) {
            return value.toString();
        }
        if (value instanceof Number || value instanceof Character || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof java.util.Date) {
            return String.valueOf(((java.util.Date) value).getTime());
        }
        return null;
    }

    /**
     * 明文快照，用于 {@code proceed()} 之后恢复参数对象。
     *
     * <p>恢复是幂等且容错的：单个字段恢复失败不会影响其余字段，也不会抛出异常
     * ——它运行在 {@code finally} 里，抛异常会掩盖业务异常。</p>
     */
    public static class Snapshot {

        /** 空快照，用于无需处理的分支，避免每次分配。 */
        public static final Snapshot EMPTY = new Snapshot() {
            @Override
            public void restore() {
                // 无记录可恢复
            }
        };

        private final List<Entry> entries = new ArrayList<>();

        void record(Object owner, FieldMeta field, Object original) {
            entries.add(new Entry(owner, field, original));
        }

        /** 把另一个快照的记录并入本快照，用于组合多个处理路径。 */
        void mergeFrom(Snapshot other) {
            if (other == null || other == this) {
                return;
            }
            entries.addAll(other.entries);
            other.entries.clear();
        }

        /** 记录 Map 中某个键被替换前的原始值。 */
        void recordNamed(java.util.Map<?, ?> map, String key, Object original) {
            entries.add(new Entry(map, key, original));
        }

        /** 恢复所有被加密的字段为原始明文。 */
        public void restore() {
            // 逆序恢复，处理同一对象在嵌套结构中出现多次的情况
            for (int i = entries.size() - 1; i >= 0; i--) {
                Entry e = entries.get(i);
                try {
                    e.restore();
                } catch (RuntimeException ex) {
                    log.warn("恢复参数原始值失败，参数对象上可能残留密文：{}", e, ex);
                }
            }
            entries.clear();
        }

        public int size() {
            return entries.size();
        }

        public boolean isEmpty() {
            return entries.isEmpty();
        }

        /**
         * 一条待恢复记录，有两种形态：
         * <ul>
         *   <li><b>字段</b>：{@code field != null}，恢复时写回 owner 的该字段；</li>
         *   <li><b>Map 键</b>：{@code field == null}，{@code mapKey} 是键名，
         *       {@code original} 是原始值，恢复时 {@code map.put(mapKey, original)}。</li>
         * </ul>
         */
        private static final class Entry {
            final Object owner;
            final FieldMeta field;
            /** Map 形态下的键名；字段形态为 null。 */
            final String mapKey;
            /** 原始值（字段形态）或原始值（Map 形态）。 */
            final Object original;

            Entry(Object owner, FieldMeta field, Object original) {
                this.owner = owner;
                this.field = field;
                this.mapKey = null;
                this.original = original;
            }

            Entry(java.util.Map<?, ?> map, String mapKey, Object original) {
                this.owner = map;
                this.field = null;
                this.mapKey = mapKey;
                this.original = original;
            }

            @SuppressWarnings("unchecked")
            void restore() {
                if (field != null) {
                    field.set(owner, original);
                } else {
                    ((java.util.Map<Object, Object>) owner).put(mapKey, original);
                }
            }

            @Override
            public String toString() {
                return field != null ? field.toString() : ("map[" + mapKey + "]");
            }
        }
    }
}
