package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.enums.DesensitizeRule;

/** 嵌套实体：验证多层脱敏。 */
public class Address {

    @Desensitize(rule = DesensitizeRule.ADDRESS)
    private String detail;

    @Desensitize(rule = DesensitizeRule.FIXED_PHONE)
    private String phone;

    public Address() {
    }

    public Address(String detail, String phone) {
        this.detail = detail;
        this.phone = phone;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
