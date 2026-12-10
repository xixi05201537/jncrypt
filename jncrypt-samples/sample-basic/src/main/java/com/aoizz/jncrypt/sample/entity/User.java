package com.aoizz.jncrypt.sample.entity;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.QueryMode;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户实体 —— 全部安全策略都在注解里声明。
 *
 * <pre>
 * 字段策略对照表
 * ────────────────────────────────────────────────────────────────────
 * 字段        策略              数据库        接口返回
 * ────────────────────────────────────────────────────────────────────
 * name        只脱敏            张三丰        张**
 * mobile      只脱敏            13812348000   138****8000
 * idCard      加密 + 脱敏        密文          110***********1234
 * email       加密 + 脱敏        密文          zhan********@example.com
 * accountNo   确定性加密         确定性密文    明文（可等值查询）
 * remark      只加密            密文          完整明文
 * age         无策略            30            30
 * ────────────────────────────────────────────────────────────────────
 * </pre>
 */
@TableName("t_user")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 姓名：只脱敏，库里存明文。 */
    @Desensitize(rule = DesensitizeRule.CHINESE_NAME)
    private String name;

    /** 手机号：只脱敏，库里存明文。 */
    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;

    /**
     * 身份证：入库加密，出库先解密再脱敏。
     *
     * <p>接口永远看不到完整身份证 —— 这是最典型的「加密 + 脱敏」组合。</p>
     */
    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    @TableField("id_card")
    private String idCard;

    /** 邮箱：加密 + 脱敏，保留域名便于识别。 */
    @Encrypt
    @Desensitize(rule = DesensitizeRule.EMAIL)
    private String email;

    /**
     * 账号：确定性加密。
     *
     * <p>同一明文恒得同一密文，因此支持 {@code where account_no = #{accountNo}}
     * 与唯一索引。代价是泄露相等性。</p>
     */
    @Encrypt(query = QueryMode.EQUAL)
    @TableField("account_no")
    private String accountNo;

    /** 备注：只加密不脱敏，接口看到明文，库里是密文。 */
    @Encrypt
    private String remark;

    /** 普通字段，无任何策略，用于对比。 */
    private Integer age;

    private LocalDateTime createdAt;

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

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getAccountNo() {
        return accountNo;
    }

    public void setAccountNo(String accountNo) {
        this.accountNo = accountNo;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
