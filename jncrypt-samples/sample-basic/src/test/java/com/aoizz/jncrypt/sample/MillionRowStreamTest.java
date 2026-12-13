package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import com.aoizz.jncrypt.sample.mapper.StreamMapper;
import org.apache.ibatis.cursor.Cursor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.hikari.data-source-properties.useCursorFetch=true",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@EnabledIfSystemProperty(named = "stream.million", matches = "true")
@Transactional
class MillionRowStreamTest {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StreamMapper mapper;

    @Test
    void streamMillionRows() throws IOException {
        jdbc.execute("CREATE TEMPORARY TABLE stream_seed (id_card VARCHAR(256), account_no VARCHAR(256))");
        try {
            User seed = new User();
            seed.setIdCard("110101199001011234");
            seed.setAccountNo("ACC-stream");
            mapper.seed(seed);
            assertTrue(jdbc.queryForObject("SELECT id_card FROM stream_seed", String.class).startsWith("ENC$"));
            jdbc.execute("CREATE TEMPORARY TABLE stream_rows (id BIGINT PRIMARY KEY, mobile VARCHAR(20), "
                    + "id_card VARCHAR(256), account_no VARCHAR(256))");
            try {
                assertEquals(1_000_000, jdbc.update("INSERT INTO stream_rows WITH RECURSIVE numbers(num) AS "
                        + "(SELECT 0 UNION ALL SELECT num+1 FROM numbers WHERE num<999) "
                        + "SELECT major.num*1000+minor.num+1, '13812348000', seed.* FROM numbers major "
                        + "CROSS JOIN numbers minor CROSS JOIN stream_seed seed"));
                Scan cursorScan = new Scan();
                try (Cursor<User> cursor = mapper.scan()) {
                    for (User user : cursor) {
                        cursorScan.verify(user);
                    }
                    assertTrue(cursor.isConsumed());
                }
                cursorScan.report("Cursor");
                Scan callbackScan = new Scan();
                mapper.visit(context -> callbackScan.verify(context.getResultObject()));
                callbackScan.report("ResultHandler");
            } finally {
                jdbc.execute("DROP TEMPORARY TABLE stream_rows");
            }
        } finally {
            jdbc.execute("DROP TEMPORARY TABLE stream_seed");
        }
    }

    private static class Scan {
        private final long start = System.nanoTime();
        private long count;
        private long sampledHeap;

        void verify(User user) {
            assertEquals(++count, user.getId().longValue());
            assertEquals("ACC-stream", user.getAccountNo());
            assertEquals("110***********1234", user.getIdCard());
            assertEquals("138****8000", user.getMobile());
            if (count % 1000 == 0) {
                Runtime runtime = Runtime.getRuntime();
                sampledHeap = Math.max(sampledHeap, runtime.totalMemory() - runtime.freeMemory());
            }
        }

        void report(String mode) {
            assertEquals(1_000_000, count);
            double seconds = (System.nanoTime() - start) / 1e9;
            System.out.printf("STREAM %s rows=%d seconds=%.2f rows/s=%.0f sampledHeapMiB=%.1f maxHeapMiB=%d%n",
                    mode, count, seconds, count / seconds, sampledHeap / 1048576.0,
                    Runtime.getRuntime().maxMemory() / 1048576);
        }
    }
}
