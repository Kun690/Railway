package com.life.bank.palm.service.rail;

import com.life.bank.palm.dao.rail.RailStockMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.concurrent.ThreadLocalRandom;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

class StockBoardRollbackMySqlTest {
    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean DataSource source() {
            int port = Integer.parseInt(System.getenv("RAIL_IT_PORT"));
            return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + port + "/railway_demo?serverTimezone=Asia/Shanghai",
                    System.getenv().getOrDefault("RAIL_DB_USERNAME","railway_app"),System.getenv("RAIL_DB_PASSWORD"));
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }
        @Bean RailStockMapper mapper(DataSource source) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(source);
            factory.setMapperLocations(new ClassPathResource("mapper/RailStockMapper.xml"));
            SqlSessionFactory sessions = factory.getObject();
            RailStockMapper real = new SqlSessionTemplate(sessions).getMapper(RailStockMapper.class);
            return mock(RailStockMapper.class,delegatesTo(real));
        }
        @Bean RailStockBoardService board(RailStockMapper mapper) { return new RailStockBoardService(mapper); }
    }

    @Test
    void refreshFailureRestoresPriorDailyRowsAndTimestamp() {
        assumeTrue(System.getenv("RAIL_IT_PORT") != null);
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(Config.class)) {
            JdbcTemplate db = new JdbcTemplate(ctx.getBean(DataSource.class));
            int id = ThreadLocalRandom.current().nextInt(900000000,999999999);
            db.update("insert into rail_project(id,name) values (?,'snapshot transaction fixture')",id);
            try {
                db.update("insert into rail_section values (?,11,'A')",id);
                db.update("insert into rail_depot values (?,?,11,'A')",id,id);
                db.update("insert into rail_stock values (?,?,?,1,0)",id,id,id);
                db.update("insert into rail_stock_day values (?,?, '2025-01-02',0,5,0,0,0,0,0)",id,id);
                db.update("update rail_project set stock_refreshed_at='2025-01-02 15:30:00' where id=?",id);
                RailStockMapper mapper = ctx.getBean(RailStockMapper.class);
                String previous = mapper.refreshedAt(id);
                doThrow(new IllegalStateException("injected after replacement")).when(mapper).markRefresh(id);
                assertThrows(IllegalStateException.class,() -> ctx.getBean(RailStockBoardService.class).refresh(id));
                assertEquals("5.00",mapper.days(id,1,id).get(0).getReceived().toPlainString());
                assertEquals(previous,mapper.refreshedAt(id));
            } finally {
                for (String table : new String[]{"rail_stock_day","rail_stock","rail_depot","rail_section"}) {
                    db.update("delete from " + table + " where project_id=?",id);
                }
                db.update("delete from rail_project where id=?",id);
            }
        }
    }
}
