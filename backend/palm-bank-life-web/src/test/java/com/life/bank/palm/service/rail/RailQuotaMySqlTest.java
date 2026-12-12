package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.benefit.config.BenefitEntitlementProperties;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class RailQuotaMySqlTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private BenefitEntitlementService service;
    private final int east = ThreadLocalRandom.current().nextInt(100000,900000);
    private final int west = east + 1000000;
    private final long first = east * 10000L;
    private boolean seeded;

    @BeforeEach void setup() throws Exception {
        String port = System.getenv("RAIL_IT_PORT");
        Assumptions.assumeTrue(port != null);
        DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + Integer.parseInt(port)
                + "/railway_demo?serverTimezone=Asia/Shanghai",System.getenv().getOrDefault("RAIL_DB_USERNAME","railway_app"),
                System.getenv("RAIL_DB_PASSWORD"));
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(ds);
        factory.setMapperLocations(new ClassPathResource("mapper/UserAiEntitlementMapper.xml"));
        service = new BenefitEntitlementService(new SqlSessionTemplate(factory.getObject()).getMapper(UserAiEntitlementMapper.class),
                new BenefitEntitlementProperties());
        tx.execute(status -> {
            for (int project : Arrays.asList(east,west)) {
                jdbc.update("insert into rail_project(id,name) values(?,'Quota IT')",project);
                jdbc.update("insert into rail_section values(?,1,'S')",project);
                jdbc.update("insert into rail_project_member(project_id,user_id) values(?,504)",project);
                jdbc.update("insert into rail_section_role values(?,1,504,'SAFETY_DIRECTOR',1)",project);
            }
            return null;
        });
        seeded = true;
    }

    private void pack(int index,int project,String expiry,int quota) {
        // Negative activity fixture IDs leave the production AUTO_INCREMENT sequence untouched.
        long id = -(first + index);
        jdbc.update("insert into ai_benefit_activity(id,activity_name,status,total_stock,available_stock,quota_amount,begin_time,end_time)"
                + " values(?,'Quota IT',1,1,0,?,now(),now()+interval 1 day)", id,quota);
        jdbc.update("insert into rail_activity(activity_id,project_id,section_id,kind,created_by) values(?,?,1,'OFFICE',504)",id,project);
        jdbc.update("insert into user_ai_entitlement(id,user_id,activity_id,total_quota,expire_time) values(?,504,?,?," + expiry + ")",
                first + index,id,quota);
    }

    private void consume() { tx.execute(status -> { service.consumeInProject(504,east); return null; }); }
    private List<Integer> usage() {
        return jdbc.queryForList("select used_quota from user_ai_entitlement where id between ? and ? order by id",
                Integer.class,first,first+4);
    }

    @Test void ordersByExpiryThenIdWithinProject() {
        pack(0,east,"null",1);
        pack(1,east,"curdate()+interval 7 day",1);
        pack(2,east,"curdate()+interval 1 day",1);
        pack(3,west,"now()+interval 1 minute",1);
        pack(4,east,"curdate()+interval 1 day",1);
        consume(); assertEquals(Arrays.asList(0,0,1,0,0),usage());
        consume(); assertEquals(Arrays.asList(0,0,1,0,1),usage());
        consume(); assertEquals(Arrays.asList(0,1,1,0,1),usage());
        consume(); assertEquals(Arrays.asList(1,1,1,0,1),usage());
        assertThrows(CommonBizException.class,this::consume);
    }

    @Test void fiftyCallsConsumeExactlyTen() throws Exception {
        pack(0,east,"null",10);
        ExecutorService pool = Executors.newFixedThreadPool(50);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> calls = new ArrayList<>();
        try {
            for (int i=0;i<50;i++) calls.add(pool.submit(() -> {
                start.await();
                try { consume(); return true; }
                catch (CommonBizException exhausted) { return false; }
            }));
            start.countDown();
            int accepted = 0;
            for (Future<Boolean> call : calls) if (call.get(30,TimeUnit.SECONDS)) accepted++;
            assertEquals(10,accepted);
            assertEquals(Collections.singletonList(10),usage());
        } finally { pool.shutdownNow(); }
    }

    @AfterEach void cleanup() {
        if (!seeded) return;
        tx.execute(status -> {
            jdbc.update("delete from user_ai_entitlement where activity_id between ? and ?",-(first+4),-first);
            jdbc.update("delete from rail_activity where project_id in (?,?)",east,west);
            jdbc.update("delete from ai_benefit_activity where id between ? and ?",-(first+4),-first);
            for (String table : Arrays.asList("rail_section_role","rail_project_member","rail_section"))
                jdbc.update("delete from "+table+" where project_id in (?,?)",east,west);
            jdbc.update("delete from rail_project where id in (?,?)",east,west);
            return null;
        });
    }
}
