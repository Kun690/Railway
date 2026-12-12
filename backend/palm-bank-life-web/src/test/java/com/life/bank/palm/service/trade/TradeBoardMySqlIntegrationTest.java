package com.life.bank.palm.service.trade;

import com.life.bank.palm.dao.trade.mapper.TradeBoardMapper;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 使用 BOARD_IT_DB_URL/USERNAME/PASSWORD；只允许专用 palm_board_it 库。 */
class TradeBoardMySqlIntegrationTest {
    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate jdbc;
    private static TradeBoardTaskService service;
    private static final int USER = 780001;
    private static final int OTHER = 780002;

    @BeforeAll
    static void initialize() throws Exception {
        String url = System.getenv("BOARD_IT_DB_URL");
        assumeTrue(url != null && !url.isEmpty(), "未配置专用 MySQL 看板测试库");
        assertTrue(url.matches("(?i)^jdbc:mysql://127\\.0\\.0\\.1:3306/palm_board_it(?:\\?.*)?$"),
                "只能连接本机 palm_board_it 隔离测试库");
        DriverManagerDataSource source = new DriverManagerDataSource();
        source.setDriverClassName("com.mysql.cj.jdbc.Driver");
        source.setUrl(url);
        source.setUsername(System.getenv("BOARD_IT_DB_USERNAME"));
        source.setPassword(System.getenv("BOARD_IT_DB_PASSWORD"));
        TestConfig.source = source;
        jdbc = new JdbcTemplate(source);
        assertEquals("palm_board_it", jdbc.queryForObject("select database()", String.class));
        jdbc.execute("create table if not exists user (id int primary key, is_delete tinyint not null default 0) engine=InnoDB");
        jdbc.execute("create table if not exists trade_record (id bigint primary key, request_no varchar(64),"
                + "trade_channel int, trade_type int, pay_user_id int, payee_user_id int, amount decimal(18,2),"
                + "pay_account varchar(64),payee_account varchar(64),remark varchar(64),trade_time datetime(3),"
                + "update_time datetime,is_delete tinyint default 0) engine=InnoDB");
        jdbc.execute("create table if not exists trade_board (id int primary key auto_increment,amount decimal(18,2) not null,"
                + "user_trade_type tinyint not null,date_type tinyint not null,date_position int not null,"
                + "create_time datetime not null,update_time datetime not null,user_id int not null,"
                + "trade_channel_name varchar(64) not null) engine=InnoDB");
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        service = context.getBean(TradeBoardTaskService.class);
    }

    @BeforeEach
    void prepare() {
        jdbc.execute("drop trigger if exists board_it_reject_insert");
        jdbc.update("delete from trade_board where user_id in (?,?)", USER, OTHER);
        jdbc.update("delete from trade_record where id in (780001,780002,780003,780004)");
        jdbc.update("delete from user where id in (?,?)", USER, OTHER);
        jdbc.update("insert into user(id) values (?),(?)", USER, OTHER);
        jdbc.update("insert into trade_record(id,trade_channel,trade_type,pay_user_id,payee_user_id,amount,trade_time)"
                + " values (780001,1,1,-1,?,1.10,now()),(780002,2,1,-1,?,2.20,now()),"
                + "(780003,3,2,?,?,0.40,now()),(780004,1,1,-1,?,9.00,now())", USER, USER, USER, OTHER, OTHER);
    }

    @AfterAll
    static void close() {
        if (context != null) {
            jdbc.execute("drop trigger if exists board_it_reject_insert");
            context.close();
        }
    }

    @Test
    void shouldRebuildIdempotentlyAndKeepOtherUsersSnapshot() {
        service.refreshUserSnapshot(OTHER);
        TradeBoardSnapshot first = service.refreshUserSnapshot(USER);
        service.refreshUserSnapshot(USER);
        assertEquals(90, count(USER));
        assertEquals(90, count(OTHER));
        assertEquals("3.30", first.getSeries(1, 1).get(6).getAmount());
        assertEquals("0.40", first.getSeries(2, 1).get(6).getAmount());
        assertEquals(0, jdbc.queryForObject("select count(*) from trade_board where create_time is null or update_time is null", Integer.class));
    }

    @Test
    void shouldRollBackDeletionWhenSnapshotInsertionFails() {
        service.refreshUserSnapshot(USER);
        Integer originalFirstId = jdbc.queryForObject("select min(id) from trade_board where user_id=?", Integer.class, USER);
        jdbc.execute("create trigger board_it_reject_insert before insert on trade_board for each row"
                + " signal sqlstate '45000' set message_text='isolated snapshot failure'");
        try {
            assertThrows(RuntimeException.class, () -> service.refreshUserSnapshot(USER));
            assertEquals(90, count(USER));
            assertEquals(originalFirstId, jdbc.queryForObject("select min(id) from trade_board where user_id=?", Integer.class, USER));
        } finally {
            jdbc.execute("drop trigger if exists board_it_reject_insert");
        }
    }

    @Test
    @Timeout(30)
    void shouldSerializeConcurrentRefreshWithoutDuplicateRows() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) futures.add(executor.submit(() -> {
                try { start.await(); } catch (InterruptedException exception) { throw new IllegalStateException(exception); }
                service.refreshUserSnapshot(USER);
            }));
            start.countDown();
            for (Future<?> future : futures) future.get(20, TimeUnit.SECONDS);
            assertEquals(90, count(USER));
            assertEquals(90, jdbc.queryForObject("select count(distinct user_trade_type,date_type,date_position,trade_channel_name)"
                    + " from trade_board where user_id=?", Integer.class, USER));
        } finally { executor.shutdownNow(); }
    }

    private int count(int user) {
        return jdbc.queryForObject("select count(*) from trade_board where user_id=?", Integer.class, user);
    }

    @Configuration
    @EnableTransactionManagement
    static class TestConfig {
        static DataSource source;
        @Bean DataSource dataSource() { return source; }
        @Bean DataSourceTransactionManager transactionManager(DataSource dataSource) { return new DataSourceTransactionManager(dataSource); }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/*.xml"));
            return factory.getObject();
        }
        @Bean MapperFactoryBean<UserMapper> userMapper(SqlSessionFactory factory) { return mapper(UserMapper.class, factory); }
        @Bean MapperFactoryBean<TradeRecordMapper> tradeRecordMapper(SqlSessionFactory factory) { return mapper(TradeRecordMapper.class, factory); }
        @Bean MapperFactoryBean<TradeBoardMapper> tradeBoardMapper(SqlSessionFactory factory) { return mapper(TradeBoardMapper.class, factory); }
        @Bean TradeBoardTaskService taskService() { return new TradeBoardTaskService(); }
        private <T> MapperFactoryBean<T> mapper(Class<T> type, SqlSessionFactory factory) {
            MapperFactoryBean<T> bean = new MapperFactoryBean<>(type);
            bean.setSqlSessionFactory(factory);
            return bean;
        }
    }
}
