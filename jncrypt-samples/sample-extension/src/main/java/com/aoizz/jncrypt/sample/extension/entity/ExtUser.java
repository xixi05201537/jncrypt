package com.aoizz.jncrypt.sample.extension.entity;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.QueryMode;
import com.aoizz.jncrypt.sample.extension.desensitize.CustomMaskHandler;
import com.aoizz.jncrypt.sample.extension.desensitize.KeepLastFourHandler;
import com.aoizz.jncrypt.sample.extension.desensitize.UsernameMaskHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 扩展示例实体 —— 演示所有扩展点如何组合使用。
 *
 * <pre>
 * 字段          扩展点                                        效果
 * ─────────────────────────────────────────────────────────────────────────────
 * loginName     UsernameMaskHandler（自定义脱敏）               ab***f
 * idCard        KeepLastFourHandler + XOR 算法                  **************1234
 * aesField      AESCBC 算法（自定义 AES）                       加密入库
 * accountNo     SM4DET 内置确定性算法                           可等值查询
 * mobile        内置 MOBILE 规则 + 自定义遮蔽字符 (#)            138####8000
 * secret        CustomMaskHandler（自定义保留位数）              ab****gh
 * ─────────────────────────────────────────────────────────────────────────────
 * </pre>
 */
@TableName("t_ext_user")
public class ExtUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 自定义脱敏：登录名按长度分档 */
    @Desensitize(handler = UsernameMaskHandler.class)
    @TableField("login_name")
    private String loginName;

    /** 自定义算法（XOR）+ 自定义脱敏（只保留后 4 位） */
    @Encrypt(algorithm = "XOR")
    @Desensitize(handler = KeepLastFourHandler.class)
    @TableField("id_card")
    private String idCard;

    /** 自定义算法（AES-CBC） */
    @Encrypt(algorithm = "AESCBC")
    @TableField("aes_field")
    private String aesField;

    /** 内置确定性算法，支持等值查询 */
    @Encrypt(query = QueryMode.EQUAL)
    @TableField("account_no")
    private String accountNo;

    /** 内置规则 + 自定义遮蔽字符 */
    @Desensitize(rule = DesensitizeRule.MOBILE, maskChar = '#')
    private String mobile;

    /** 自定义保留位数：head=2, tail=2 */
    @Desensitize(handler = CustomMaskHandler.class, prefixKeep = 2, suffixKeep = 2)
    private String secret;

    /**
     * 生日：用 TypeHandler 加解密，<b>不加任何注解</b>。
     *
     * <p>由 {@code ExtUserMapper} 上的 {@code @Result(typeHandler=...)} 声明，
     * 演示「不改实体也能加密」的接入方式。</p>
     */
    private java.util.Date birthday;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getLoginName() {
        return loginName;
    }

    public void setLoginName(String loginName) {
        this.loginName = loginName;
    }

    public String getIdCard() {
        return idCard;
    }

    public void setIdCard(String idCard) {
        this.idCard = idCard;
    }

    public String getAesField() {
        return aesField;
    }

    public void setAesField(String aesField) {
        this.aesField = aesField;
    }

    public String getAccountNo() {
        return accountNo;
    }

    public void setAccountNo(String accountNo) {
        this.accountNo = accountNo;
    }

    public String getMobile() {
        return mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public java.util.Date getBirthday() {
        return birthday;
    }

    public void setBirthday(java.util.Date birthday) {
        this.birthday = birthday;
    }
}
