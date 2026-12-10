package com.aoizz.jncrypt.mybatis;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MyBatis-Plus {@code Wrapper} 适配。
 *
 * <p>MP 用 Wrapper 构造条件时，SQL 里是
 * {@code where account_no = #{ew.paramNameValuePairs.MPGENVAL1}}，
 * 参数被放进 {@code Wrapper.paramNameValuePairs} 这个 Map，键是自动生成的
 * {@code MPGENVAL1}。参数名与实体字段名毫无关联，按名字匹配完全失效。</p>
 *
 * <p>这里做两件事：</p>
 * <ol>
 *   <li>从 Wrapper 的 SQL 片段解析出「参数键 → 列名」；</li>
 *   <li>直接改写 {@code paramNameValuePairs} 里的值为密文。</li>
 * </ol>
 *
 * <p>全程用反射访问 MP 内部结构，<b>不引入对 mybatis-plus 的编译期依赖</b>——
 * 组件要能在没有 MP 的项目里正常工作，也不能绑死某个 MP 版本。
 * 反射失败时优雅降级（返回空，不影响主流程）。</p>
 */
public final class MybatisPlusWrapperSupport {

    /** {@code col = #{ew.paramNameValuePairs.XXX}} */
    private static final Pattern COL_EQ_WRAPPER_PARAM = Pattern.compile(
            "(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)"
                    + "(?:\\s*\\.\\s*(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)(?:[`\"\\]]?))?"
                    + "\\s*(?:=|<>|!=|like|LIKE)\\s*#\\{\\s*ew\\.paramNameValuePairs\\.([A-Za-z0-9_]+)");

    /** {@code col in (#{...MPGENVAL1},#{...MPGENVAL2})} 等，逐个收集参数键。 */
    private static final Pattern IN_WRAPPER_PARAM = Pattern.compile(
            "#\\{\\s*ew\\.paramNameValuePairs\\.([A-Za-z0-9_]+)");

    private MybatisPlusWrapperSupport() {
    }

    /**
     * 判断对象是否像 MP 的 Wrapper。
     *
     * <p>用类名判断而非 instanceof，避免编译期依赖。仅当 MP 在类路径上时才可能命中。</p>
     */
    public static boolean isWrapper(Object o) {
        if (o == null) {
            return false;
        }
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getName();
            if (n.startsWith("com.baomidou.mybatisplus.core.conditions.")
                    && n.contains("Wrapper")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 取出 Wrapper 内部的 {@code paramNameValuePairs}。
     *
     * @return 实际的 Map 引用（可直接修改），取不到返回 null
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> paramNameValuePairs(Object wrapper) {
        if (!isWrapper(wrapper)) {
            return null;
        }
        try {
            Field f = findField(wrapper.getClass(), "paramNameValuePairs");
            if (f == null) {
                return null;
            }
            f.setAccessible(true);
            Object v = f.get(wrapper);
            return v instanceof Map ? (Map<String, Object>) v : null;
        } catch (RuntimeException | IllegalAccessException e) {
            return null;
        }
    }

    /**
     * 从 Wrapper 解析「参数键 → 列名」。
     *
     * @return 不可变映射；解析失败返回空表
     */
    public static Map<String, String> paramKeyToColumn(Object wrapper) {
        if (!isWrapper(wrapper)) {
            return Collections.emptyMap();
        }
        String sql = sqlSegment(wrapper);
        if (sql == null || sql.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<>();

        // 先处理等值 / like：能精确拿到列名
        Matcher m = COL_EQ_WRAPPER_PARAM.matcher(sql);
        while (m.find()) {
            String column = m.group(2) != null ? m.group(2) : m.group(1);
            out.put(m.group(3), column);
        }

        // in / 其它形态：只能拿参数键，列名在片段前部，做尽力匹配
        Matcher in = IN_WRAPPER_PARAM.matcher(sql);
        while (in.find()) {
            String key = in.group(1);
            if (out.containsKey(key)) {
                continue;
            }
            String column = columnBefore(sql, in.start());
            if (column != null) {
                out.put(key, column);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /** 取某个参数占位符之前最近的列名（用于 in (...) 这类形态）。 */
    private static String columnBefore(String sql, int paramStart) {
        int inIdx = sql.lastIndexOf(" in", paramStart);
        if (inIdx < 0) {
            inIdx = sql.lastIndexOf(" IN", paramStart);
        }
        if (inIdx < 0) {
            return null;
        }
        // 从 in 往前找列名
        int end = inIdx;
        while (end > 0 && Character.isWhitespace(sql.charAt(end - 1))) {
            end--;
        }
        int start = end;
        while (start > 0) {
            char c = sql.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '"' || c == '`') {
                start--;
            } else {
                break;
            }
        }
        if (start >= end) {
            return null;
        }
        String name = sql.substring(start, end).replace("\"", "").replace("`", "");
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            name = name.substring(dot + 1);
        }
        return name.isEmpty() ? null : name;
    }

    /** 取 Wrapper 的 SQL 片段。 */
    public static String sqlSegment(Object wrapper) {
        if (!isWrapper(wrapper)) {
            return null;
        }
        try {
            Method m = wrapper.getClass().getMethod("getSqlSegment");
            Object v = m.invoke(wrapper);
            return v instanceof CharSequence ? v.toString() : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * 取 Wrapper 绑定的实体对象（{@code new QueryWrapper<>(entity)} 的实体）。
     *
     * <p>这种写法下 MP 会把实体的非空字段转成 where 条件，但条件是<b>在
     * getSqlSegment 之后</b>由内部根据 entity 动态生成的，
     * {@code paramNameValuePairs} 里是空的。因此必须直接改实体上的值。</p>
     *
     * @return 实体对象；没有实体条件时返回 null
     */
    public static Object entity(Object wrapper) {
        if (!isWrapper(wrapper)) {
            return null;
        }
        try {
            Field f = findField(wrapper.getClass(), "entity");
            if (f == null) {
                return null;
            }
            f.setAccessible(true);
            Object v = f.get(wrapper);
            // entity 可能就是 Wrapper 自身（空构造时），排除掉避免自引用
            return v == wrapper ? null : v;
        } catch (RuntimeException | IllegalAccessException e) {
            return null;
        }
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                // 继续向上找
            }
        }
        return null;
    }

    /** 列名归一化，便于与字段名比对。 */
    public static String normalize(String name) {
        return name == null ? null : name.replace("_", "").toLowerCase(Locale.ROOT);
    }
}
