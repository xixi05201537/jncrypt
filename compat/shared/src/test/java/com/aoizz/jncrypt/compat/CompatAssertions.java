package com.aoizz.jncrypt.compat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 跨版本共享的断言集合。
 *
 * <p>每个组合只需要提供数据源与 Mapper，剩下的验证都走这里，
 * 保证「不同版本测的是同一件事」，矩阵结果才可比较。</p>
 */
public final class CompatAssertions {

    private CompatAssertions() {
    }

    /** 直连 JDBC 读原始列值，绕过 MyBatis。 */
    public static String raw(Connection conn, long id, String column) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + column + " FROM t_user WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * 单条插入的核心断言。
     *
     * @param storedRaw 从数据库直读的 id_card 值
     * @param loadedIdCard 通过 MyBatis 查回来的 id_card
     */
    public static void assertInsertAndRead(String storedRaw, String loadedIdCard,
                                           String loadedName, String loadedMobile,
                                           String originalIdCard) {
        assertTrue(storedRaw != null && storedRaw.startsWith("ENC$"),
                "入库必须是密文，实际：" + storedRaw);
        assertNotEquals(originalIdCard, storedRaw, "库中不应出现原始身份证");

        assertEquals("110***********1234", loadedIdCard,
                "应先解密再脱敏");
        assertNotEquals(originalIdCard, loadedIdCard, "不应回吐完整明文");
        assertTrue(loadedName.contains("*"), "姓名应脱敏，实际：" + loadedName);
        assertTrue(loadedMobile.startsWith("138****"), "手机号应脱敏，实际：" + loadedMobile);
    }

    /** 主键回填 + 原对象保持明文。 */
    public static void assertWriteRestoresSource(CompatUser user, String expectedIdCard) {
        assertNotNull(user.getId(), "自增主键必须回填到原对象");
        assertEquals(expectedIdCard, user.getIdCard(),
                "插入后原对象必须恢复明文，否则业务无法继续使用该对象");
    }

    /** 解密失败时不得把密文泄漏给业务层。 */
    public static void assertCorruptedCipherNotExposed(String idCard) {
        assertNull(idCard, "解密失败必须置 null，不能把密文交给业务层");
    }
}
