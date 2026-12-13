package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.mybatis.StatementFilter;
import org.apache.ibatis.annotations.CacheNamespace;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SessionIsolationTest {
    @CacheNamespace(readWrite = false)
    interface CachedMapper {
        @Select("SELECT mobile, id_card AS idCard, search_key AS searchKey FROM t_user")
        List<User> all();
    }

    private User sample() {
        return new User("张三", "13812348000", "110101199001011234", "lookup");
    }

    @Test
    void rollbackDiscardsInsertAndUpdateWithoutChangingArguments() {
        SqlSessionFactory factory = SqlSessionSupport.createFactory(SqlSessionSupport.createDataSource());
        User user = sample();
        try (SqlSession session = factory.openSession(false)) {
            session.getMapper(UserMapper.class).insert(user);
            session.rollback();
            assertEquals("lookup", user.getSearchKey());
            assertTrue(session.getMapper(UserMapper.class).selectAll().isEmpty());
            session.getMapper(UserMapper.class).insert(user);
            session.commit();
            user.setMobile("13900000001");
            session.getMapper(UserMapper.class).updateById(user);
            session.rollback();
        }
        try (SqlSession session = factory.openSession()) {
            assertEquals("138****8000", session.getMapper(UserMapper.class).selectById(user.getId()).getMobile());
        }
    }

    @Test
    void readOnlySecondLevelCacheCannotBePoisonedByReturnedCopies() {
        SqlSessionFactory factory = SqlSessionSupport.createFactory(SqlSessionSupport.createDataSource());
        factory.getConfiguration().addMapper(CachedMapper.class);
        try (SqlSession session = factory.openSession(true)) {
            session.getMapper(UserMapper.class).insert(sample());
            User first = session.getMapper(CachedMapper.class).all().get(0);
            assertEquals("138****8000", first.getMobile());
            first.setMobile("changed");
            session.commit();
        }
        assertEquals(1, factory.getConfiguration().getCache(CachedMapper.class.getName()).getSize());
        try (SqlSession session = factory.openSession()) {
            User next = session.getMapper(CachedMapper.class).all().get(0);
            assertEquals("138****8000", next.getMobile());
            assertEquals("lookup", next.getSearchKey());
        }
    }

    @Test
    void statementExclusionsBypassBothDirections() {
        DataSource source = SqlSessionSupport.createDataSource();
        StatementFilter filter = statement -> !statement.getId().endsWith(".selectAll");
        SqlSessionFactory factory = SqlSessionSupport.createFactory(source, true, true, filter, SqlSessionSupport.KEY);
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(sample());
            User raw = mapper.selectAll().get(0);
            assertTrue(raw.getIdCard().startsWith("ENC$"));
            assertEquals("13812348000", raw.getMobile());
        }
        for (boolean enabled : new boolean[]{true, false}) {
            SqlSessionFactory bypass = SqlSessionSupport.createFactory(source, true, enabled, statement -> false, SqlSessionSupport.KEY);
            try (SqlSession session = bypass.openSession()) {
                User user = sample();
                session.getMapper(UserMapper.class).insert(user);
                assertEquals("lookup", session.getMapper(UserMapper.class).selectById(user.getId()).getSearchKey());
            }
        }
    }
}
