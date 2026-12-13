package com.aoizz.jncrypt.sample;

import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StreamingBoundaryTest {
    private final SqlSessionFactory factory = SqlSessionSupport.createFactory(SqlSessionSupport.createDataSource());

    @Test
    void emptyResultsNeverInvokeCallback() throws Exception {
        try (SqlSession session = factory.openSession()) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            try (Cursor<User> cursor = mapper.scan("missing")) {
                assertFalse(cursor.iterator().hasNext());
                assertTrue(cursor.isConsumed());
                assertFalse(cursor.isOpen());
            }
            mapper.visit("missing", context -> fail("empty result must not trigger handler"));
        }
    }

    @Test
    void earlyCloseDoesNotConsumeRemainingRows() throws Exception {
        try (SqlSession session = factory.openSession()) {
            UserMapper mapper = seed(session);
            Cursor<User> cursor = mapper.scan("key");
            try (Cursor<User> open = cursor) {
                Iterator<User> rows = open.iterator();
                assertTrue(rows.hasNext());
                assertTrue(rows.hasNext());
                assertEquals("138****8000", rows.next().getMobile());
                assertTrue(open.isOpen());
                assertThrows(IllegalStateException.class, open::iterator);
            }
            assertFalse(cursor.isOpen());
            assertFalse(cursor.isConsumed());
            assertEquals(0, cursor.getCurrentIndex());
            assertEquals(2, mapper.selectBySearchKey("key").size());
        }
    }

    @Test
    void callbackFailureDoesNotPoisonNextQuery() {
        try (SqlSession session = factory.openSession()) {
            UserMapper mapper = seed(session);
            IllegalStateException failure = new IllegalStateException("consumer failed");
            PersistenceException thrown = assertThrows(PersistenceException.class, () ->
                    mapper.visit("key", context -> { throw failure; }));
            Throwable cause = thrown;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertSame(failure, cause);
            List<User> results = new ArrayList<>();
            mapper.visit("key", context -> {
                assertFalse(context.isStopped());
                results.add(context.getResultObject());
                assertEquals(results.size(), context.getResultCount());
            });
            assertEquals(2, results.size());
            assertEquals("139****0001", results.get(1).getMobile());
            assertEquals("key", results.get(1).getSearchKey());
        }
    }

    @Test
    void databaseFailureRestoresEncryptedParameters() {
        try (SqlSession session = factory.openSession()) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            User oversized = new User(String.join("", java.util.Collections.nCopies(65, "x")),
                    "13812348000", "110101199001011234", "key");
            assertThrows(PersistenceException.class, () -> mapper.insert(oversized));
            assertEquals("110101199001011234", oversized.getIdCard());
            assertEquals("key", oversized.getSearchKey());
            assertTrue(mapper.selectAll().isEmpty());
        }
    }

    private UserMapper seed(SqlSession session) {
        UserMapper mapper = session.getMapper(UserMapper.class);
        mapper.insert(new User("张三", "13812348000", "110101199001011234", "key"));
        mapper.insert(new User("李四", "13900000001", "110101199002022345", "key"));
        mapper.insert(new User("王五", "13700000002", null, "other"));
        return mapper;
    }
}
