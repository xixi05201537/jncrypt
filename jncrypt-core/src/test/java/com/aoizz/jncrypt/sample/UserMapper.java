package com.aoizz.jncrypt.sample;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.ResultType;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.session.ResultHandler;

import java.util.List;
import java.util.Map;

public interface UserMapper {

    @Insert("INSERT INTO t_user(name, mobile, id_card, search_key) "
            + "VALUES(#{name}, #{mobile}, #{idCard}, #{searchKey})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Select("SELECT id, name, mobile, id_card AS idCard, search_key AS searchKey "
            + "FROM t_user WHERE id = #{id}")
    User selectById(@Param("id") Long id);

    @Select("SELECT id, name, mobile, id_card AS idCard, search_key AS searchKey FROM t_user")
    List<User> selectAll();

    @Select("SELECT id, mobile, id_card AS idCard, search_key AS searchKey "
            + "FROM t_user WHERE search_key = #{key} ORDER BY id")
    Cursor<User> scan(@Param("key") String key);

    @Select("SELECT id, mobile, id_card AS idCard, search_key AS searchKey "
            + "FROM t_user WHERE search_key = #{key} ORDER BY id")
    @ResultType(User.class)
    void visit(@Param("key") String key, ResultHandler<User> handler);

    /** 确定性密文的等值查询：参数须按同样方式加密才能命中。 */
    @Select("SELECT id, name, mobile, id_card AS idCard, search_key AS searchKey "
            + "FROM t_user WHERE search_key = #{key}")
    List<User> selectBySearchKey(@Param("key") String key);

    /** 返回 Map：验证无实体类型时的处理。 */
    @Select("SELECT id, name, mobile FROM t_user WHERE id = #{id}")
    Map<String, Object> selectAsMap(@Param("id") Long id);

    /** 批量插入：foreach 场景。 */
    @Insert("<script>INSERT INTO t_user(name, mobile, id_card, search_key) VALUES "
            + "<foreach collection='list' item='u' separator=','>"
            + "(#{u.name}, #{u.mobile}, #{u.idCard}, #{u.searchKey})"
            + "</foreach></script>")
    int insertBatch(@Param("list") List<User> users);

    @Insert("UPDATE t_user SET mobile = #{mobile}, id_card = #{idCard} WHERE id = #{id}")
    int updateById(User user);
}
