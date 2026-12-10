package com.aoizz.jncrypt.tk;

import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedJdbcTypes;
import org.apache.ibatis.type.MappedTypes;

/**
 * String 字段加解密 TypeHandler。
 *
 * <p>用于 Mapper XML 声明式接入：</p>
 *
 * <pre>{@code
 * <result column="id_card" property="idCard"
 *         typeHandler="com.aoizz.jncrypt.tk.EncryptStringTypeHandler"/>
 * }</pre>
 *
 * <p>或全局注册后按 Java 类型自动匹配（注意 String 有 MyBatis 内置 handler，
 * 全局注册不会自动替换，仍需显式声明）。</p>
 */
@MappedTypes(String.class)
@MappedJdbcTypes({JdbcType.VARCHAR, JdbcType.CHAR, JdbcType.LONGVARCHAR})
public class EncryptStringTypeHandler extends AbstractCryptTypeHandler<String> {

    public EncryptStringTypeHandler() {
        super(String.class);
    }

    @Override
    protected String toStringValue(String value) {
        return value;
    }

    @Override
    protected String fromString(String text) {
        return text;
    }
}
