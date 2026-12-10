package com.aoizz.jncrypt.compat;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.QueryMode;

/**
 * 跨版本共享的测试实体。
 *
 * <p>刻意不用 Lombok，避免把 Lombok 与 JDK 版本的兼容问题混进矩阵结果。</p>
 */
public class CompatUser {

    private Long id;

    @Desensitize(rule = DesensitizeRule.CHINESE_NAME)
    private String name;

    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;

    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    private String idCard;

    @Encrypt(query = QueryMode.EQUAL)
    private String accountNo;

    /** 非持久化字段，用于验证嵌套与自引用。 */
    private CompatUser manager;

    public CompatUser() {
    }

    public CompatUser(String name, String mobile, String idCard, String accountNo) {
        this.name = name;
        this.mobile = mobile;
        this.idCard = idCard;
        this.accountNo = accountNo;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getMobile() {
        return mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public String getIdCard() {
        return idCard;
    }

    public void setIdCard(String idCard) {
        this.idCard = idCard;
    }

    public String getAccountNo() {
        return accountNo;
    }

    public void setAccountNo(String accountNo) {
        this.accountNo = accountNo;
    }

    public CompatUser getManager() {
        return manager;
    }

    public void setManager(CompatUser manager) {
        this.manager = manager;
    }
}
