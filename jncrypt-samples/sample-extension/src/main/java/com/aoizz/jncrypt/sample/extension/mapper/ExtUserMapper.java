package com.aoizz.jncrypt.sample.extension.mapper;

import com.aoizz.jncrypt.sample.extension.entity.ExtUser;
import com.aoizz.jncrypt.sample.extension.handler.EncryptDateTypeHandler;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

import java.util.Date;

/**
 * Mapper —— 同时演示「注解方案」与「TypeHandler 方案」。
 *
 * <p>注意 {@link #selectBirthday} / {@link #insertWithBirthday} 用的是
 * TypeHandler，而 {@code BaseMapper} 的 CRUD 走注解方案。</p>
 */
@Mapper
public interface ExtUserMapper extends BaseMapper<ExtUser> {

    /** 按确定性加密字段查询（传明文）。 */
    @Select("SELECT * FROM t_ext_user WHERE account_no = #{accountNo}")
    ExtUser selectByAccountNo(@Param("accountNo") String accountNo);

    // ══════════════════════════════════════════════════════
    //  TypeHandler 方式：实体不需要任何注解
    // ══════════════════════════════════════════════════════

    /**
     * 用 TypeHandler 加密 Date 字段。
     *
     * <p>插入时 {@code birthday} 会被 {@link EncryptDateTypeHandler} 转成时间戳字符串
     * 再加密；读取时自动解密并转回 {@link Date}。</p>
     */
    @Insert("INSERT INTO t_ext_user(login_name, mobile, birthday) VALUES("
            + "#{loginName}, #{mobile}, "
            + "#{birthday, typeHandler=com.aoizz.jncrypt.sample.extension.handler.EncryptDateTypeHandler})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertWithBirthday(ExtUser user);

    /** 读取并用 TypeHandler 解密 Date 字段。 */
    @Select("SELECT id, login_name, mobile, birthday FROM t_ext_user WHERE id = #{id}")
    @Results({
            @Result(column = "id", property = "id"),
            @Result(column = "login_name", property = "loginName"),
            @Result(column = "mobile", property = "mobile"),
            @Result(column = "birthday", property = "birthday",
                    typeHandler = EncryptDateTypeHandler.class)
    })
    ExtUser selectBirthday(@Param("id") Long id);

    /** 仅用于读取 birthday 原始存储值（测试断言「库里是密文」）。 */
    @Select("SELECT birthday FROM t_ext_user WHERE id = #{id}")
    String selectRawBirthday(@Param("id") Long id);
}
