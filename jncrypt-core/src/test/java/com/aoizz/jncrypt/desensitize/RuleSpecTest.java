package com.aoizz.jncrypt.desensitize;

import com.aoizz.jncrypt.desensitize.rules.BuiltinRules;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 脱敏规则输出规格测试。
 *
 * <p>每一条断言都直接对应产品规格表里给的示例，保证实现与文档一致。</p>
 */
class RuleSpecTest {

    private static DesensitizeMeta meta(DesensitizeRule rule, int head, int tail) {
        return new DesensitizeMeta(rule, head, tail, '*', "field", "com.demo.Entity");
    }

    /** 调用指定规则。 */
    private static String mask(DesensitizeRule rule, String input) {
        DesensitizeHandler h = BuiltinRules.get(rule);
        return h.mask(input, meta(rule, 0, 0));
    }

    @Test
    @DisplayName("姓名脱敏：张三 → 张*")
    void nameMask() {
        assertEquals("张*", mask(DesensitizeRule.CHINESE_NAME, "张三"));
        assertEquals("张**", mask(DesensitizeRule.CHINESE_NAME, "张三丰"));
        assertEquals("司***", mask(DesensitizeRule.CHINESE_NAME, "司马相如"));
        // 单字姓名无法保留又遮蔽，整体遮蔽
        assertEquals("*", mask(DesensitizeRule.CHINESE_NAME, "李"));
    }

    @Test
    @DisplayName("电话脱敏：13812345678 → 138****5678")
    void phoneMask() {
        assertEquals("138****5678", mask(DesensitizeRule.MOBILE, "13812345678"));
        assertEquals("138****8000", mask(DesensitizeRule.MOBILE, "13812348000"));

        // 固话
        assertEquals("010****6666", mask(DesensitizeRule.FIXED_PHONE, "01088886666"));
    }

    @Test
    @DisplayName("身份证脱敏：110101199003073328 → 110***********3328")
    void idCardMask() {
        // 规格要求：保留前 3 后 4
        assertEquals("110***********3328",
                mask(DesensitizeRule.ID_CARD, "110101199003073328"));

        assertEquals("110***********1234",
                mask(DesensitizeRule.ID_CARD, "110101199001011234"));
    }

    @Test
    @DisplayName("邮箱脱敏：zhangsan@example.com → zhan****@example.com")
    void emailMask() {
        assertEquals("zhan****@example.com",
                mask(DesensitizeRule.EMAIL, "zhangsan@example.com"));

        // 本地部分超过 4 位时，保留前 4
        assertEquals("user*******@qq.com",
                mask(DesensitizeRule.EMAIL, "username123@qq.com"));

        // 本地部分不超过 4 位时整体遮蔽本地部分
        assertEquals("****@qq.com", mask(DesensitizeRule.EMAIL, "test@qq.com"));
    }

    @Test
    @DisplayName("银行卡脱敏：6222020200099998888 → 6222 **** **** 8888")
    void bankCardMask() {
        assertEquals("6222 **** **** 8888",
                mask(DesensitizeRule.BANK_CARD, "6222020200099998888"));

        assertEquals("6222 **** **** 0123",
                mask(DesensitizeRule.BANK_CARD, "6222021234567890123"));
    }

    @Test
    @DisplayName("地址脱敏：北京市朝阳区XX街道 → 北京市朝阳区********")
    void addressMask() {
        // 规格要求：保留前 6，后面固定 8 个遮蔽字符
        assertEquals("北京市朝阳区********",
                mask(DesensitizeRule.ADDRESS, "北京市朝阳区XX街道"));

        // 不论原长度多少，遮蔽部分都是固定 8 位——
        // 避免字符数本身泄露「几号楼几单元」这类信息
        assertEquals("北京市朝阳区********",
                mask(DesensitizeRule.ADDRESS, "北京市朝阳区建国路1号院3栋2单元501室"));

        // 不超过 6 个字符时整体遮蔽
        assertEquals("****", mask(DesensitizeRule.ADDRESS, "北京朝阳"));
    }

    @Test
    @DisplayName("全脱敏：所有字符替换为 *，长度不变")
    void allMask() {
        assertEquals("****", mask(DesensitizeRule.HIDE, "abcd"));
        assertEquals("*****", mask(DesensitizeRule.HIDE, "企业安全组"));
    }

    @Test
    @DisplayName("自定义脱敏：指定起始与结束位置")
    void customMask() {
        DesensitizeHandler retain = BuiltinRules.get(DesensitizeRule.RETAIN);

        // head=2, tail=2
        assertEquals("ab****gh",
                retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 2, 2)));

        // head=1, tail=0
        assertEquals("a*******",
                retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 1, 0)));

        // head=0, tail=3
        assertEquals("*****fgh",
                retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 0, 3)));
    }

    @Test
    @DisplayName("宁可多遮：保留位数覆盖全文时整体遮蔽")
    void overRetentionFallsBackToAllMask() {
        DesensitizeHandler retain = BuiltinRules.get(DesensitizeRule.RETAIN);
        // head + tail >= 长度，说明数据格式不符合预期，不能露出原文
        assertEquals("****", retain.mask("abcd", meta(DesensitizeRule.RETAIN, 3, 3)));
        assertEquals("***", retain.mask("abc", meta(DesensitizeRule.RETAIN, 2, 2)));
    }

    @Test
    @DisplayName("全部规则对空串安全")
    void allRulesHandleEmpty() {
        for (DesensitizeRule rule : new DesensitizeRule[]{
                DesensitizeRule.CHINESE_NAME, DesensitizeRule.ID_CARD,
                DesensitizeRule.MOBILE, DesensitizeRule.EMAIL,
                DesensitizeRule.BANK_CARD, DesensitizeRule.ADDRESS,
                DesensitizeRule.HIDE, DesensitizeRule.CAR_LICENSE}) {
            DesensitizeHandler h = BuiltinRules.get(rule);
            if (h == null) {
                continue;
            }
            assertEquals("", h.mask("", meta(rule, 0, 0)),
                    rule + " 对空串应返回空串");
        }
    }

    @Test
    @DisplayName("车牌脱敏：京A12345 → 京A****5")
    void carLicenseMask() {
        assertEquals("京A****5", mask(DesensitizeRule.CAR_LICENSE, "京A12345"));
    }
}
