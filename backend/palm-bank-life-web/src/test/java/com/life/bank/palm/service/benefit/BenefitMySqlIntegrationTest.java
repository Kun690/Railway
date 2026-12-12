package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.service.benefit.config.BenefitEntitlementProperties;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 使用 -Dit.mysql.url=jdbc:mysql://127.0.0.1:3306/palm_p3_it 显式启用。
 * 测试仅允许操作专用 palm_p3_it 库，避免误清理业务数据。
 */
class BenefitMySqlIntegrationTest {

    private static AnnotationConfigApplicationContext context;
    private static DataSource dataSource;
    private static BenefitClaimIssuanceService issuanceService;
    private static BenefitEntitlementService entitlementService;

    @BeforeAll
    static void initialize() throws Exception {
        String url = System.getProperty("it.mysql.url");
        assumeTrue(url != null && !url.trim().isEmpty(), "未配置 it.mysql.url，跳过真实 MySQL 验证");
        assertTrue(url.matches("(?i)^jdbc:mysql://[^/]+/palm_p3_it(?:\\?.*)?$"),
                "MySQL 集成测试只能连接 palm_p3_it 专用库");

        TestConfig.url = url;
        TestConfig.username = System.getProperty("it.mysql.username", "root");
        TestConfig.password = System.getProperty("it.mysql.password", "");
        dataSource = TestConfig.createDataSource();
        recreateSchema();

        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        issuanceService = context.getBean(BenefitClaimIssuanceService.class);
        entitlementService = context.getBean(BenefitEntitlementService.class);
    }

    @AfterAll
    static void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void resetData() throws Exception {
        execute("delete from user_ai_entitlement");
        execute("delete from ai_benefit_claim");
        execute("delete from ai_benefit_activity");
    }

    @Test
    void shouldIssueOnceAndRollbackWholeTransactionWhenStockIsEmpty() throws Exception {
        insertActivity(1001L, 1);
        BenefitClaimEvent first = BenefitClaimEvent.now("mysql-event-1", 1001L, 701, 100,
                "mysql-request-1");

        issuanceService.issue(first);
        issuanceService.issue(first);

        assertEquals(0, queryInt("select available_stock from ai_benefit_activity where id = 1001"));
        assertEquals(1, queryInt("select count(*) from ai_benefit_claim where event_id = 'mysql-event-1' and claim_status = 1"));
        assertEquals(1, queryInt("select count(*) from user_ai_entitlement where activity_id = 1001 and user_id = 701 and total_quota = 100"));

        BenefitClaimEvent outOfStock = BenefitClaimEvent.now("mysql-event-2", 1001L, 702, 100,
                "mysql-request-2");
        assertThrows(BenefitIssuanceException.class, () -> issuanceService.issue(outOfStock));

        assertEquals(0, queryInt("select count(*) from ai_benefit_claim where event_id = 'mysql-event-2'"),
                "消费事务失败时 PROCESSING 领取记录也必须回滚");
        assertEquals(0, queryInt("select count(*) from user_ai_entitlement where user_id = 702"));
    }

    @Test
    @Timeout(40)
    void shouldNeverConsumeMoreThanGrantedQuotaUnderConcurrency() throws Exception {
        insertActivity(1002L, 1);
        issuanceService.issue(BenefitClaimEvent.now("mysql-event-3", 1002L, 703, 10,
                "mysql-request-3"));

        int requestCount = 50;
        ExecutorService executor = Executors.newFixedThreadPool(24);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < requestCount; index++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    try {
                        entitlementService.consumeOne(703);
                        success.incrementAndGet();
                    } catch (CommonBizException expected) {
                        rejected.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(35, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(10, success.get());
        assertEquals(40, rejected.get());
        assertEquals(10, queryInt("select used_quota from user_ai_entitlement where user_id = 703"));
        assertEquals(2, queryInt("select status from user_ai_entitlement where user_id = 703"));
    }

    private static void recreateSchema() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("drop table if exists user_ai_entitlement");
            statement.execute("drop table if exists ai_benefit_claim");
            statement.execute("drop table if exists ai_benefit_activity");
            ScriptUtils.executeSqlScript(connection,
                    new FileSystemResource(findProjectFile("docs/sql/p1-benefit-activity-migration.sql")));
            ScriptUtils.executeSqlScript(connection,
                    new FileSystemResource(findProjectFile("docs/sql/p3-ai-entitlement-migration.sql")));
        }
    }

    private static Path findProjectFile(String relativePath) {
        Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int level = 0; level < 4 && current != null; level++, current = current.getParent()) {
            Path candidate = current.resolve(relativePath);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("找不到项目文件: " + relativePath);
    }

    private static void insertActivity(long id, int stock) throws Exception {
        execute("insert into ai_benefit_activity "
                + "(id, activity_name, status, total_stock, available_stock, quota_amount, begin_time, end_time, version) values ("
                + id + ", 'P3 MySQL IT', 1, " + stock + ", " + stock
                + ", 100, date_sub(now(), interval 1 day), date_add(now(), interval 1 day), 0)");
    }

    private static void execute(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static int queryInt(String sql) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class TestConfig {

        private static String url;
        private static String username;
        private static String password;

        static DataSource createDataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource();
            source.setDriverClassName("com.mysql.cj.jdbc.Driver");
            source.setUrl(url);
            source.setUsername(username);
            source.setPassword(password);
            return source;
        }

        @Bean
        DataSource dataSource() {
            return createDataSource();
        }

        @Bean
        SqlSessionFactory sqlSessionFactory(DataSource source) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(source);
            factory.setMapperLocations(
                    new ClassPathResource("mapper/AiBenefitActivityMapper.xml"),
                    new ClassPathResource("mapper/AiBenefitClaimMapper.xml"),
                    new ClassPathResource("mapper/UserAiEntitlementMapper.xml"));
            return factory.getObject();
        }

        @Bean
        MapperFactoryBean<AiBenefitActivityMapper> activityMapper(SqlSessionFactory factory) {
            MapperFactoryBean<AiBenefitActivityMapper> bean = new MapperFactoryBean<>();
            bean.setMapperInterface(AiBenefitActivityMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }

        @Bean
        MapperFactoryBean<AiBenefitClaimMapper> claimMapper(SqlSessionFactory factory) {
            MapperFactoryBean<AiBenefitClaimMapper> bean = new MapperFactoryBean<>();
            bean.setMapperInterface(AiBenefitClaimMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }

        @Bean
        MapperFactoryBean<UserAiEntitlementMapper> entitlementMapper(SqlSessionFactory factory) {
            MapperFactoryBean<UserAiEntitlementMapper> bean = new MapperFactoryBean<>();
            bean.setMapperInterface(UserAiEntitlementMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        BenefitClaimIssuanceService issuanceService(AiBenefitClaimMapper claimMapper,
                                                     AiBenefitActivityMapper activityMapper,
                                                     UserAiEntitlementMapper entitlementMapper) {
            return new BenefitClaimIssuanceService(claimMapper, activityMapper, entitlementMapper);
        }

        @Bean
        BenefitEntitlementProperties entitlementProperties() {
            BenefitEntitlementProperties properties = new BenefitEntitlementProperties();
            properties.setConsumeRetryTimes(50);
            properties.validate();
            return properties;
        }

        @Bean
        BenefitEntitlementService entitlementService(UserAiEntitlementMapper entitlementMapper,
                                                       BenefitEntitlementProperties properties) {
            return new BenefitEntitlementService(entitlementMapper, properties);
        }
    }
}
