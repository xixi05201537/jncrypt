package com.aoizz.jncrypt.mybatis;

import org.apache.ibatis.mapping.MappedStatement;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 按 statementId 过滤，决定某条 SQL 是否参与加解密/脱敏。
 *
 * <p>典型用途：跳过审计日志表、跳过内部管理台的明文查询、跳过数据迁移脚本。</p>
 */
public interface StatementFilter {

    boolean allow(MappedStatement ms);

    /** 全部放行。 */
    StatementFilter ALLOW_ALL = ms -> true;

    /**
     * 按 statementId 规则过滤。
     *
     * @param skipExact   精确匹配的 statementId
     * @param skipPattern 正则匹配；命中即跳过
     * @param onlyPattern 若不为空，则只有命中它的才处理
     */
    static StatementFilter of(Collection<String> skipExact,
                              Collection<String> skipPattern,
                              Collection<String> onlyPattern) {
        Set<String> exact = skipExact == null
                ? Collections.emptySet() : new LinkedHashSet<>(skipExact);

        Pattern[] skipPats = compile(skipPattern);
        Pattern[] onlyPats = compile(onlyPattern);

        return ms -> {
            String id = ms.getId();
            if (exact.contains(id)) {
                return false;
            }
            for (Pattern p : skipPats) {
                if (p.matcher(id).matches()) {
                    return false;
                }
            }
            if (onlyPats.length > 0) {
                for (Pattern p : onlyPats) {
                    if (p.matcher(id).matches()) {
                        return true;
                    }
                }
                return false;
            }
            return true;
        };
    }

    /**
     * 跳过写操作，只对查询生效。
     *
     * <p>注意：这会同时跳过去重里的加密，通常只在迁移工具中使用。</p>
     */
    static StatementFilter readOnly(StatementFilter delegate) {
        return ms -> (ms.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.SELECT
                || ms.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.UNKNOWN)
                && delegate.allow(ms);
    }

    static Pattern[] compile(Collection<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return new Pattern[0];
        }
        Pattern[] out = new Pattern[patterns.size()];
        int i = 0;
        for (String p : patterns) {
            if (p != null && !p.trim().isEmpty()) {
                out[i++] = Pattern.compile(p.trim());
            }
        }
        if (i == out.length) {
            return out;
        }
        Pattern[] trimmed = new Pattern[i];
        System.arraycopy(out, 0, trimmed, 0, i);
        return trimmed;
    }
}
