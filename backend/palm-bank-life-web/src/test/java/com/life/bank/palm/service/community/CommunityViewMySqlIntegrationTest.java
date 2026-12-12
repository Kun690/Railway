package com.life.bank.palm.service.community;

import com.life.bank.palm.dao.community.mapper.*;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.*;
import org.springframework.core.io.*;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Uses three uniquely reserved view_it_* tables in the existing isolated palm_p3_it schema.
 * Never connects to palm_bank; refuses to overwrite pre-existing view fixtures. */
class CommunityViewMySqlIntegrationTest {
    static AnnotationConfigApplicationContext context;
    static JdbcTemplate jdbc; static CommunityViewService service; static boolean ownsTables;
    static final AtomicBoolean failEvent = new AtomicBoolean();
    static final AtomicInteger committedHeat = new AtomicInteger();
    @BeforeAll static void setup() throws Exception {
        String url = System.getenv("VIEW_IT_DB_URL"); assumeTrue(url != null && !url.isEmpty());
        assertTrue(url.matches("^jdbc:mysql://127\\.0\\.0\\.1:3306/palm_p3_it(?:\\?.*)?$"));
        DriverManagerDataSource source = new DriverManagerDataSource(); source.setDriverClassName("com.mysql.cj.jdbc.Driver");
        source.setUrl(url); source.setUsername(System.getenv("VIEW_IT_DB_USERNAME")); source.setPassword(System.getenv("VIEW_IT_DB_PASSWORD"));
        TestConfig.source = source; jdbc = new JdbcTemplate(source);
        assertEquals("palm_p3_it", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='palm_p3_it'"
                + " AND TABLE_NAME IN ('view_it_post','view_it_daily','view_it_heat')", Integer.class), "不覆盖既有测试表");
        ownsTables = true;
        jdbc.execute("CREATE TABLE view_it_post (id BIGINT PRIMARY KEY,title VARCHAR(128),content TEXT,rich_content TEXT,"
                + "user_id INT,zan_cnt INT DEFAULT 0,collect_cnt INT DEFAULT 0,view_cnt INT DEFAULT 0,create_time DATETIME,update_time DATETIME) ENGINE=InnoDB");
        runMigration(source, "v1.3-community-view-migration.sql"); runMigration(source, "p4-hot-post-event-migration.sql");
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        context = new AnnotationConfigApplicationContext(TestConfig.class); service = context.getBean(CommunityViewService.class);
    }
    static String isolated(String sql) {
        return sql.replace("community_post_heat_event", "view_it_heat").replace("community_post_view", "view_it_daily")
                .replace("community_post", "view_it_post");
    }
    static void runMigration(DataSource source, String name) throws Exception {
        Path path = Paths.get("..", "docs", "sql", name);
        if (!Files.exists(path)) path = Paths.get("docs", "sql", name);
        String sql = isolated(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
        try (Connection connection = source.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), "UTF-8"));
        }
    }
    @BeforeEach void fixture() {
        failEvent.set(false); committedHeat.set(0);
        jdbc.update("DELETE FROM view_it_daily"); jdbc.update("DELETE FROM view_it_heat"); jdbc.update("DELETE FROM view_it_post");
        jdbc.update("INSERT INTO view_it_post(id,user_id,view_cnt) VALUES (42,8,0)");
    }
    @AfterAll static void cleanup() {
        RequestContextUtil.clearContext(); if (context != null) context.close();
        if (ownsTables) {
            jdbc.execute("DROP TABLE IF EXISTS view_it_daily"); jdbc.execute("DROP TABLE IF EXISTS view_it_heat");
            jdbc.execute("DROP TABLE IF EXISTS view_it_post");
        }
    }
    static boolean view(int user) {
        UserPO viewer = new UserPO(); viewer.setId(user); RequestContextUtil.initUser(viewer);
        try { return service.recordView(42L).isCounted(); } finally { RequestContextUtil.clearContext(); }
    }
    int number(String query) { return jdbc.queryForObject(query, Integer.class); }
    void facts(int count) {
        assertEquals(count, number("SELECT view_cnt FROM view_it_post WHERE id=42"));
        assertEquals(count, number("SELECT COUNT(*) FROM view_it_daily"));
        assertEquals(count, number("SELECT COUNT(*) FROM view_it_heat")); assertEquals(count, committedHeat.get());
    }
    @Test @Timeout(30) void parallelRetriesCommitExactlyOneFactCounterAndEvent() throws Exception {
        assertEquals(1, concurrent(false, 24)); facts(1);
    }
    @Test @Timeout(30) void differentUsersEachCountOnce() throws Exception {
        assertEquals(8, concurrent(true, 8)); facts(8);
    }
    int concurrent(boolean differentUsers, int attempts) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8); CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) { final int user = differentUsers ? 100 + i : 7;
                results.add(pool.submit(() -> { start.await(); return view(user); })); }
            start.countDown(); int counted = 0; for (Future<Boolean> result : results) if (result.get(20, TimeUnit.SECONDS)) counted++;
            return counted;
        } finally { pool.shutdownNow(); }
    }
    @Test void rollsBackAllThreeWritesAndAllowsRetry() {
        failEvent.set(true); assertThrows(RuntimeException.class, () -> view(7)); facts(0);
        failEvent.set(false); assertTrue(view(7)); assertFalse(view(7)); facts(1);
    }
    @Test void yesterdayDoesNotSuppressTodayAndAuthorDoesNotCount() {
        jdbc.update("INSERT INTO view_it_daily(post_id,viewer_id,view_day) VALUES(42,7,?)",
                java.time.LocalDate.parse(CommunityViewService.viewDay(java.time.Instant.now())).minusDays(1).toString());
        assertFalse(view(8)); assertTrue(view(7)); assertFalse(view(7));
        assertEquals(1, number("SELECT view_cnt FROM view_it_post WHERE id=42"));
        assertEquals(2, number("SELECT COUNT(*) FROM view_it_daily"));
        assertEquals(1, number("SELECT COUNT(*) FROM view_it_heat")); assertEquals(1, committedHeat.get());
    }
    @Test void jvmTimezoneDoesNotShiftPersistedShanghaiDay() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
            assertTrue(view(7));
            assertEquals(CommunityViewService.viewDay(java.time.Instant.now()),
                    jdbc.queryForObject("SELECT DATE_FORMAT(view_day,'%Y-%m-%d') FROM view_it_daily WHERE viewer_id=7", String.class));
        } finally { TimeZone.setDefault(original); }
    }
    @Configuration @EnableTransactionManagement static class TestConfig {
        static DataSource source;
        @Bean DataSource dataSource() { return source; }
        @Bean DataSourceTransactionManager transactionManager() { return new DataSourceTransactionManager(source); }
        @Bean SqlSessionFactory sqlSessionFactory() throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean(); factory.setDataSource(source);
            List<Resource> resources = new ArrayList<>();
            for (String name : new String[]{"CommunityPostMapper", "CommunityPostViewMapper", "CommunityPostHeatEventMapper"}) {
                try (java.io.InputStream input = new ClassPathResource("mapper/" + name + ".xml").getInputStream()) {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(); byte[] buffer = new byte[4096]; int read;
                    while ((read = input.read(buffer)) != -1) bytes.write(buffer, 0, read);
                    resources.add(new ByteArrayResource(isolated(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8), "isolated-" + name));
                }
            }
            factory.setMapperLocations(resources.toArray(new Resource[0])); return factory.getObject();
        }
        @Bean CommunityViewService service(SqlSessionFactory factory) {
            SqlSessionTemplate session = new SqlSessionTemplate(factory);
            CommunityPostHeatEventMapper realEvents = session.getMapper(CommunityPostHeatEventMapper.class);
            CommunityPostHeatEventMapper events = mock(CommunityPostHeatEventMapper.class);
            when(events.insert(any())).thenAnswer(call -> {
                int written = realEvents.insert(call.getArgument(0));
                if (failEvent.get()) throw new IllegalStateException("isolated failure after real heat insert"); return written;
            });
            HotPostRankingService hot = mock(HotPostRankingService.class);
            doAnswer(call -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { committedHeat.incrementAndGet(); }
                }); return null;
            }).when(hot).recordViewAfterCommit(anyLong(), any());
            return new CommunityViewService(session.getMapper(CommunityPostMapper.class), session.getMapper(CommunityPostViewMapper.class),
                    events, hot, mock(CommunityViewGate.class));
        }
    }
}
