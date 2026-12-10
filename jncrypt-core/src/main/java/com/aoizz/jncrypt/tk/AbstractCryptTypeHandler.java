package com.aoizz.jncrypt.tk;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 加解密类型处理器基类。
 *
 * <p>与注解方案<b>二选一</b>使用，适合不想在实体上加注解、或只能在 Mapper XML 里
 * 声明映射的团队：</p>
 *
 * <pre>{@code
 * <result column="id_card" property="idCard"
 *         typeHandler="com.aoizz.jncrypt.tk.EncryptStringTypeHandler"/>
 * }</pre>
 *
 * <p>子类只需实现 {@link #toStringValue(Object)} / {@link #fromString(String, Class)}。</p>
 *
 * <p><b>注意</b>：同一字段不要同时用注解和 TypeHandler，否则会重复加解密。
 * 引擎的密文前缀判定（{@code ENC$}）会让重复加密短路，但仍建议只选一种方案。</p>
 *
 * @param <T> Java 类型
 */
public abstract class AbstractCryptTypeHandler<T> extends BaseTypeHandler<T> {

    /** 未显式指定时使用的全局引擎，由 starter 注入。 */
    private static volatile CryptoEngine globalEngine;

    private final CryptoEngine engine;
    private final Class<T> javaType;

    protected AbstractCryptTypeHandler(Class<T> javaType) {
        this(null, javaType);
    }

    protected AbstractCryptTypeHandler(CryptoEngine engine, Class<T> javaType) {
        this.engine = engine;
        this.javaType = javaType;
    }

    /** 由自动装配在启动时注入全局引擎。 */
    public static void setGlobalEngine(CryptoEngine e) {
        globalEngine = e;
    }

    protected CryptoEngine engine() {
        CryptoEngine e = this.engine != null ? this.engine : globalEngine;
        if (e == null) {
            throw new IllegalStateException(
                    "CryptoEngine 未初始化。使用 TypeHandler 时请确保 jncrypt starter 已生效，"
                            + "或通过构造方法显式传入 CryptoEngine");
        }
        return e;
    }

    // ─────────────────────────────────────────────
    //  子类实现：Java 值与字符串的互转
    // ─────────────────────────────────────────────

    /** 把 Java 值转为字符串再加密。 */
    protected abstract String toStringValue(T value);

    /** 解密后的字符串转回 Java 值。 */
    protected abstract T fromString(String text);

    // ─────────────────────────────────────────────
    //  写入：加密
    // ─────────────────────────────────────────────

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, T parameter,
                                    JdbcType jdbcType) throws SQLException {
        String plain = toStringValue(parameter);
        String cipher = engine().encrypt(plain, null, null);
        ps.setString(i, cipher);
    }

    // ─────────────────────────────────────────────
    //  读取：解密
    // ─────────────────────────────────────────────

    @Override
    public T getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return decode(rs.getString(columnName));
    }

    @Override
    public T getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return decode(rs.getString(columnIndex));
    }

    @Override
    public T getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return decode(cs.getString(columnIndex));
    }

    private T decode(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isEmpty()) {
            return fromString("");
        }
        // 非密文（历史明文）原样返回，支持渐进迁移
        String plain = engine().decrypt(raw);
        if (plain == null) {
            return null;
        }
        return fromString(plain);
    }
}
