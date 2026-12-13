package com.aoizz.jncrypt.mybatis;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.sample.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class MapperFallbackTest {
    interface Lookup {
        @Select({"SELECT * FROM t_user", "WHERE search_key = #{alias}"}) void select();
        @Update("UPDATE t_user SET name = 'new' WHERE search_key = #{alias}") void update();
        @Insert("INSERT INTO archive SELECT * FROM t_user WHERE search_key = #{alias}") void insert();
        @Delete("DELETE FROM t_user WHERE search_key = #{alias}") void delete();
        void xml();
        @Select({}) void empty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"select", "update", "insert", "delete", "xml", "empty", "dynamic", "missing", "bare"})
    void resolvesSqlOrFallsBackToFieldName(String source) throws Exception {
        Configuration config = new Configuration();
        MetaResolver resolver = new MetaResolver();
        CryptoEngine engine = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"),
                "SM4CBC", FailStrategy.THROW);
        CryptoProcessor processor = new CryptoProcessor(resolver, new ObjectGraphWalker(resolver), engine);
        JncryptInterceptor interceptor = new JncryptInterceptor(processor, null, null, true, false);
        String id = Lookup.class.getName() + "." + source;
        if (source.equals("missing")) id = "unmapped.Mapper.load";
        if (source.equals("bare")) id = "load";
        boolean annotated = Arrays.asList("select", "insert", "update", "delete").contains(source);
        String parameter = annotated ? "alias" : "searchKey";
        SqlSource sql = argument -> {
            if (source.equals("dynamic") && argument == null) throw new IllegalArgumentException("requires input");
            return new BoundSql(config, "SELECT * FROM t_user WHERE search_key = ?", Collections.emptyList(), argument);
        };
        ResultMap resultMap = new ResultMap.Builder(config, "user", User.class, Collections.emptyList()).build();
        MappedStatement statement = new MappedStatement.Builder(config, id, sql, SqlCommandType.SELECT)
                .resultMaps(Collections.singletonList(resultMap)).build();
        Map<String, Object> params = new HashMap<>();
        params.put(parameter, "lookup");
        Executor target = (Executor) Proxy.newProxyInstance(Executor.class.getClassLoader(), new Class<?>[]{Executor.class},
                (proxy, method, arguments) -> {
                    assertEquals(engine.encrypt("lookup", null, "EQUAL"), params.get(parameter));
                    return Collections.emptyList();
                });
        Executor executor = (Executor) interceptor.plugin(target);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertTrue(executor.query(statement, params, RowBounds.DEFAULT, null).isEmpty());
            assertEquals("lookup", params.get(parameter));
        }
    }
}
