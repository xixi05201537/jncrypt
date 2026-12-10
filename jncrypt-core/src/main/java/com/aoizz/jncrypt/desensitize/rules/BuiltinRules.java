package com.aoizz.jncrypt.desensitize.rules;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

import java.util.EnumMap;
import java.util.Map;

/**
 * 内置规则实现表。
 *
 * <p>每个规则都是无状态纯函数，编译期解析后缓存为 {@link DesensitizeHandler} 实例，
 * 运行期不再有任何分支判断。</p>
 */
public final class BuiltinRules {

    private static final Map<DesensitizeRule, DesensitizeHandler> HANDLERS =
            new EnumMap<>(DesensitizeRule.class);

    static {
        // 姓名：张三三 → 张**；司马相如 → 司***（保留首 1 位）
        register(DesensitizeRule.CHINESE_NAME,
                (s, m) -> Masks.middle(s, 1, 0, m.maskChar()));

        // 身份证：110101199003073328 → 110***********3328（保留前 3 后 4）
        register(DesensitizeRule.ID_CARD,
                (s, m) -> Masks.middle(s, 3, 4, m.maskChar()));

        // 手机号：保留前 3 后 4
        register(DesensitizeRule.MOBILE,
                (s, m) -> Masks.middle(s, 3, 4, m.maskChar()));

        // 固话：01088886666 → 010****6666
        register(DesensitizeRule.FIXED_PHONE,
                (s, m) -> Masks.middle(s, 3, 4, m.maskChar()));

        // 银行卡：6222020200099998888 → 6222 **** **** 8888
        // 固定 4 组显示：前 4 位 + 中间 8 个遮蔽字符（分两组）+ 后 4 位。
        // 不按原长度分组，因为卡号有 16/19 位等多种长度，
        // 按长度分组会得到 5 组（6222 **** **** ***8 888），既难看又泄露位数。
        register(DesensitizeRule.BANK_CARD, BuiltinRules::maskBankCard);

        // 邮箱：abcdef@qq.com → ab***@qq.com
        register(DesensitizeRule.EMAIL, BuiltinRules::maskEmail);

        // 密码：全遮蔽为固定 6 位，不暴露原长度
        register(DesensitizeRule.PASSWORD,
                (s, m) -> Masks.all(Math.min(s.length(), 6), m.maskChar()));

        // 地址：北京市朝阳区XX街道 → 北京市朝阳区********
        // 保留前 6 个字符（省市区），后面固定 8 个遮蔽字符，不随原长度变化
        register(DesensitizeRule.ADDRESS, BuiltinRules::maskAddress);

        // 车牌：京A12345 → 京A***5
        register(DesensitizeRule.CAR_LICENSE,
                (s, m) -> Masks.middle(s, 2, 1, m.maskChar()));

        // RETAIN / HIDE 依赖注解参数，引擎会直接调用而不是走本表
        register(DesensitizeRule.RETAIN, (s, m) ->
                Masks.middle(s, m.prefixKeep(), m.suffixKeep(), m.maskChar()));
        register(DesensitizeRule.HIDE, (s, m) -> Masks.all(s, m.maskChar()));
    }

    private BuiltinRules() {
    }

    private static void register(DesensitizeRule rule, DesensitizeHandler handler) {
        HANDLERS.put(rule, handler);
    }

    /**
     * 邮箱脱敏：本地部分保留前 4 位，域名完整保留。
     *
     * <pre>
     * zhangsan@example.com → zhan****@example.com
     * </pre>
     *
     * <p>无 {@code @} 或本地部分不超过 4 位时，整体遮蔽本地部分（宁可多遮）。</p>
     */
    private static String maskEmail(String s, DesensitizeMeta m) {
        int at = s.lastIndexOf('@');
        if (at <= 0) {
            return Masks.middle(s, 4, 0, m.maskChar());
        }
        String local = s.substring(0, at);
        String domain = s.substring(at);
        if (local.length() <= 4) {
            return Masks.all(local, m.maskChar()) + domain;
        }
        return local.substring(0, 4)
                + Masks.repeat(m.maskChar(), local.length() - 4)
                + domain;
    }

    /**
     * 银行卡脱敏：固定 4 组显示。
     *
     * <pre>
     * 6222020200099998888 → 6222 **** **** 8888
     * 6222021234567890123 → 6222 **** **** 0123
     * </pre>
     *
     * <p>卡号长度有多种（16/19 位），按原长度分组会得到 5 组且末组不完整。
     * 固定 4 组的输出更整齐，也不会通过分组数泄露卡号位数。</p>
     */
    private static String maskBankCard(String s, DesensitizeMeta m) {
        if (s.length() <= 8) {
            return Masks.all(s, m.maskChar());
        }
        String head = s.substring(0, 4);
        String tail = s.substring(s.length() - 4);
        String star = Masks.repeat(m.maskChar(), 4);
        return head + ' ' + star + ' ' + star + ' ' + tail;
    }

    /**
     * 地址脱敏：保留前 6 个字符，其余替换为<b>固定 8 个</b>遮蔽字符。
     *
     * <pre>
     * 北京市朝阳区XX街道 → 北京市朝阳区********
     * </pre>
     *
     * <p>用固定长度而非按原长度遮蔽，是为了不暴露详细地址的确切字数——
     * 地址的字符数本身就可能透露「是几号楼几单元」这类信息。</p>
     */
    private static String maskAddress(String s, DesensitizeMeta m) {
        final int keep = 6;
        final int fixed = 8;
        if (s.length() <= keep) {
            return Masks.all(s, m.maskChar());
        }
        return s.substring(0, keep) + Masks.repeat(m.maskChar(), fixed);
    }

    /**
     * 取内置规则的处理器。
     *
     * @return 找不到返回 null（CUSTOM 无内置实现）
     */
    public static DesensitizeHandler get(DesensitizeRule rule) {
        return HANDLERS.get(rule);
    }

    /** 某规则是否由内置表提供实现。 */
    public static boolean supports(DesensitizeRule rule) {
        return HANDLERS.containsKey(rule) && rule != DesensitizeRule.CUSTOM;
    }
}
