package com.aoizz.jncrypt.mybatis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 推断查询条件里「参数 ↔ 列名」的对应关系。
 *
 * <p>解决的问题：MyBatis 自动映射生成的 {@code ResultMap} 不含列名信息，
 * 且 {@code BoundSql.getSql()} 已把 {@code #{key}} 替换为 {@code ?}，
 * 因此当 Mapper 写成 {@code where search_key = #{key}} 时，
 * 无法直接得知 {@code key} 对应哪个列。</p>
 *
 * <p>策略分两级，任一成功即可：</p>
 * <ol>
 *   <li><b>原始 SQL 可用时</b>（注解 {@code @Select} 或 XML 静态 SQL）：解析
 *       {@code 列名 = #{参数名}}，得到精确映射；</li>
 *   <li><b>只有 BoundSql 时</b>：按 {@code WHERE}/{@code AND} 后出现的
 *       {@code 列名 = ?} 收集列名，与 {@code ParameterMapping} 的 property
 *       按出现顺序配对。</li>
 * </ol>
 *
 * <p>解析失败一律返回空表，不影响主流程——参数名与字段名一致的场景本来就不依赖它。</p>
 */
public final class ParamColumnBinder {

    /** {@code col = #{param}} / {@code col = #{param,jdbcType=X}}，列名可带别名与引号。 */
    private static final Pattern COL_EQ_PLACEHOLDER = Pattern.compile(
            "(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)(?:[`\"\\]]?)"
                    + "(?:\\s*\\.\\s*(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)(?:[`\"\\]]?))?"
                    + "\\s*(?:=|<>|!=)\\s*#\\{\\s*([A-Za-z_][A-Za-z0-9_.]*)[^}]*}");

    /** {@code col = ?}，用于 BoundSql 形态（占位符已被替换）。 */
    private static final Pattern COL_EQ_QUESTION = Pattern.compile(
            "(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)(?:[`\"\\]]?)"
                    + "(?:\\s*\\.\\s*(?:[`\"\\[]?)([A-Za-z_][A-Za-z0-9_]*)(?:[`\"\\]]?))?"
                    + "\\s*(?:=|<>|!=)\\s*\\?");

    private ParamColumnBinder() {
    }

    /**
     * 从含 {@code #{}} 占位符的原始 SQL 解析「参数名 → 列名」。
     *
     * @return 不可变映射；无匹配时为空表
     */
    public static Map<String, String> parse(String sql) {
        if (sql == null || sql.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = COL_EQ_PLACEHOLDER.matcher(sql);
        while (m.find()) {
            String column = m.group(2) != null ? m.group(2) : m.group(1);
            String param = m.group(3);
            int dot = param.lastIndexOf('.');
            String simple = dot >= 0 ? param.substring(dot + 1) : param;
            out.put(simple.toLowerCase(Locale.ROOT), column);
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * 从已展开的 SQL（占位符为 {@code ?}）按顺序提取条件列名。
     *
     * <p>返回的列表顺序与 {@code BoundSql.getParameterMappings()} 中出现顺序一致，
     * 调用方可按位置配对。</p>
     */
    public static List<String> parseConditionColumns(String expandedSql) {
        if (expandedSql == null || expandedSql.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> columns = new ArrayList<>();
        Matcher m = COL_EQ_QUESTION.matcher(expandedSql);
        while (m.find()) {
            columns.add(m.group(2) != null ? m.group(2) : m.group(1));
        }
        return Collections.unmodifiableList(columns);
    }
}
