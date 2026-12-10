package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.QueryMode;

import java.util.List;

/** 测试实体：覆盖脱敏、加密、加密+脱敏、确定性查询、嵌套场景。 */
public class User {

    private Long id;

    @Desensitize(rule = DesensitizeRule.CHINESE_NAME)
    private String name;

    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;

    /** 加密且脱敏：读取时应先解密再脱敏。 */
    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    private String idCard;

    /** 确定性加密：支持 where id_card_query = ? 等值查询。 */
    @Encrypt(query = QueryMode.EQUAL)
    private String searchKey;

    private List<Address> addresses;

    /** 用于验证自引用不会导致死循环。 */
    private User manager;

    public User() {
    }

    public User(String name, String mobile, String idCard, String searchKey) {
        this.name = name;
        this.mobile = mobile;
        this.idCard = idCard;
        this.searchKey = searchKey;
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

    public String getSearchKey() {
        return searchKey;
    }

    public void setSearchKey(String searchKey) {
        this.searchKey = searchKey;
    }

    public List<Address> getAddresses() {
        return addresses;
    }

    public void setAddresses(List<Address> addresses) {
        this.addresses = addresses;
    }

    public User getManager() {
        return manager;
    }

    public void setManager(User manager) {
        this.manager = manager;
    }
}
