package com.aoizz.jncrypt.tk;

import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedJdbcTypes;
import org.apache.ibatis.type.MappedTypes;

/**
 * Long 字段加解密 TypeHandler。
 *
 * <p>加密后以字符串形式存储，读取时解析回 Long。适用于手机号、身份证号这类
 * 业务上用数字表示、但需要加密的字段。</p>
 */
@MappedTypes(Long.class)
@MappedJdbcTypes({JdbcType.VARCHAR, JdbcType.CHAR, JdbcType.BIGINT})
public class EncryptLongTypeHandler extends AbstractCryptTypeHandler<Long> {

    public EncryptLongTypeHandler() {
        super(Long.class);
    }

    @Override
    protected String toStringValue(Long value) {
        return String.valueOf(value);
    }

    @Override
    protected Long fromString(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
