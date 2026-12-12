package com.aoizz.jncrypt.sample.mapper;

import com.aoizz.jncrypt.sample.entity.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Mapper。
 *
 * <p>{@link BaseMapper} 提供 insert / selectById / selectList / updateById / deleteById
 * 全套 CRUD，全部自动走加解密与脱敏，不需要任何额外配置。</p>
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {

    /**
     * 确定性加密字段的等值查询：传明文即可。
     *
     * <p>拦截器会把 {@code accountNo} 参数加密成确定性密文后再比对。</p>
     */
    @Select("SELECT * FROM t_user WHERE account_no = #{accountNo}")
    User selectByAccountNo(@Param("accountNo") String accountNo);

    @Select("<script>SELECT * FROM t_user WHERE account_no IN "
            + "<foreach collection='values' item='candidate' open='(' separator=',' close=')'>"
            + "#{candidate}</foreach></script>")
    User selectByAccountCandidates(@Param("values") List<String> values);

    /** 按姓名模糊查询（脱敏字段不加密，可以正常 like）。 */
    @Select("SELECT * FROM t_user WHERE name LIKE CONCAT('%', #{name}, '%')")
    List<User> selectByNameLike(@Param("name") String name);
}
