package com.aoizz.jncrypt.enums;

/** 查询模式。影响加密算法是否为确定性。 */
public enum QueryMode {

    /** 随机 IV，密文不可预测。不支持任何形式的 SQL 条件查询。 */
    NONE,

    /**
     * 确定性加密：同一明文恒得同一密文。
     *
     * <p>代价是泄露相等性与频率分布（相同手机号在库里是相同的密文），
     * 仅在字段需要参与 {@code where} 等值条件或唯一索引时使用。</p>
     */
    EQUAL
}
