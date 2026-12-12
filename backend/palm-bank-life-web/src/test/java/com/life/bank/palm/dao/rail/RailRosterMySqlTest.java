package com.life.bank.palm.dao.rail;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.InputStream;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RailRosterMySqlTest {
    private SqlSession session;
    private RailRosterMapper roster;

    @BeforeEach
    void openDemoTransaction() throws Exception {
        String port = System.getenv("RAIL_IT_PORT");
        assumeTrue(port != null, "Set RAIL_IT_PORT to run against the local railway_demo fixture");
        String url = "jdbc:mysql://127.0.0.1:" + Integer.parseInt(port) + "/railway_demo?serverTimezone=Asia/Shanghai";
        String user = System.getenv().getOrDefault("RAIL_DB_USERNAME", "railway_app");
        DriverManagerDataSource db = new DriverManagerDataSource(url, user, System.getenv("RAIL_DB_PASSWORD"));
        Configuration config = new Configuration(new Environment("rail-test", new JdbcTransactionFactory(), db));
        String path = "mapper/RailRosterMapper.xml";
        try (InputStream xml = getClass().getClassLoader().getResourceAsStream(path)) {
            new XMLMapperBuilder(xml, config, path, config.getSqlFragments()).parse();
        }
        session = new SqlSessionFactoryBuilder().build(config).openSession(false);
        roster = session.getMapper(RailRosterMapper.class);
    }

    @AfterEach
    void rollbackFixtureChanges() {
        if (session != null) {
            try {
                session.rollback(true);
            } finally {
                session.close();
            }
        }
    }

    @Test
    void revokingOneSectionLeavesOnlyTheOtherSectionVisible() throws Exception {
        assertEquals(2, roster.countPeople(501, 1, 11));
        try (Statement sql = session.getConnection().createStatement()) {
            assertEquals(1, sql.executeUpdate("UPDATE rail_section_role SET active=0 WHERE "
                    + "project_id=1 AND section_id=11 AND user_id=501 AND role_code='MATERIAL_CLERK'"));
        }
        session.clearCache();
        assertHidden(501, 1, 11, 1001);
        assertTrue(roster.hasScope(501, 1, 12));
        assertEquals(1, roster.scopes(501).size());
    }

    @Test
    void projectRevocationOverridesEverySectionRole() throws Exception {
        try (Statement sql = session.getConnection().createStatement()) {
            assertEquals(1, sql.executeUpdate("UPDATE rail_project_member SET active=0 WHERE project_id=1 AND user_id=504"));
        }
        assertHidden(504, 1, 11, 1001);
        assertHidden(504, 1, 12, 1004);
        assertEquals(1, roster.scopes(504).size());
        assertEquals(1, roster.countPeople(504, 2, 21));
    }

    @Test
    void multipleRolesDoNotInflateTotalsAndOrdinaryMembersSeeOnlyThemselves() {
        assertEquals(2, roster.countPeople(504, 1, 12));
        assertEquals(2, roster.people(504, 1, 12, 0, 20).size());
        assertEquals(1, roster.countPeople(502, 1, 12));
        assertEquals(Integer.valueOf(1003), roster.people(502, 1, 12, 0, 20).get(0).getId());
        assertNull(roster.person(502, 1, 12, 1004));
        assertHidden(503, 1, 11, 1001);
        assertNull(roster.person(503, 2, 21, 1001));
    }

    private void assertHidden(int actor, int project, int section, int person) {
        assertFalse(roster.hasScope(actor, project, section));
        assertEquals(0, roster.countPeople(actor, project, section));
        assertTrue(roster.people(actor, project, section, 0, 20).isEmpty());
        assertNull(roster.person(actor, project, section, person));
    }
}
