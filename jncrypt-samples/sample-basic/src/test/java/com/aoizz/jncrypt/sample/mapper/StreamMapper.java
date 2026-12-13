package com.aoizz.jncrypt.sample.mapper;

import com.aoizz.jncrypt.sample.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.ResultType;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.session.ResultHandler;

public interface StreamMapper {
    String SCAN = "SELECT id, mobile, id_card AS idCard, account_no AS accountNo FROM stream_rows ORDER BY id";

    @Insert("INSERT INTO stream_seed VALUES (#{idCard}, #{accountNo})")
    void seed(User user);

    @Select(SCAN)
    @Options(fetchSize = 1000)
    Cursor<User> scan();

    @Select(SCAN)
    @Options(fetchSize = 1000)
    @ResultType(User.class)
    void visit(ResultHandler<User> handler);
}
