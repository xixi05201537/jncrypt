package com.aoizz.jncrypt.enums;

/**
 * 内置脱敏规则。
 *
 * <p>每个规则的实现位于 {@code com.aoizz.jncrypt.desensitize.rules}，
 * 纯函数、无状态、线程安全。</p>
 */
public enum DesensitizeRule {

    /** 姓名：张三三 → 张**。保留姓氏，其余遮蔽。 */
    CHINESE_NAME,

    /** 身份证：110101199003073328 → 110***********3328。保留前 3 后 4。 */
    ID_CARD,

    /** 手机号：13812348000 → 138****8000。保留前 3 后 4。 */
    MOBILE,

    /** 固话：01088886666 → 010****6666。 */
    FIXED_PHONE,

    /** 银行卡：6222020200099998888 → 6222 **** **** 8888。 */
    BANK_CARD,

    /** 邮箱：zhangsan@example.com → zhan****@example.com。本地部分保留前 4，域名完整。 */
    EMAIL,

    /** 密码：任意 → ******。完全遮蔽。 */
    PASSWORD,

    /** 地址：北京市朝阳区XX街道 → 北京市朝阳区********。保留前 6，遮蔽部分固定 8 位。 */
    ADDRESS,

    /** 车牌：京A12345 → 京A***5。保留前 2 后 1。 */
    CAR_LICENSE,

    /** 保留首尾，中间遮蔽。首尾位数由注解或配置指定。 */
    RETAIN,

    /** 完全遮蔽，长度与「原长度」一致。 */
    HIDE,

    /** 使用 {@code @Desensitize(handler = ...)} 指定的自定义处理器。 */
    CUSTOM
}
