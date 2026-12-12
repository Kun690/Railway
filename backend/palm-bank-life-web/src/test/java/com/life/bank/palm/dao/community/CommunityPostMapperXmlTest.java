package com.life.bank.palm.dao.community;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommunityPostMapperXmlTest {

    @Test
    void railwaySearchResolvesSharedRosterAndStockVisibility() throws Exception {
        Configuration configuration = new Configuration();
        parse(configuration, "mapper/RailReportMapper.xml");
        parse(configuration, "mapper/RailStockMapper.xml");
        parse(configuration, "mapper/RailRosterMapper.xml");
        configuration.getMappedStatementNames();
        String query=configuration.getMappedStatement("com.life.bank.palm.dao.rail.RailReportMapper.searchPeople")
                .getBoundSql(new java.util.HashMap<>()).getSql();
        assertTrue(query.contains("rail_section_role") && query.contains("rail_project_member"));
    }

    @Test
    void shouldParseHotRankingStatements() throws Exception {
        Configuration configuration = new Configuration();
        parse(configuration, "mapper/CommunityPostMapper.xml");
        parse(configuration, "mapper/CommunityPostHeatEventMapper.xml");

        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.CommunityPostMapper.updateViewCntById"));
        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper.insert"));
        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper.selectSince"));
    }

    @Test
    void shouldParseBatchInteractionStatements() throws Exception {
        Configuration configuration = new Configuration();
        parse(configuration, "mapper/CommunityPostMapper.xml");
        parse(configuration, "mapper/ZanDataMapper.xml");
        parse(configuration, "mapper/CollectDataMapper.xml");
        parse(configuration, "mapper/CommentMapper.xml");

        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.ZanDataMapper.selectLikedPostIds"));
        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.CollectDataMapper.selectByUserAndPostIds"));
        assertTrue(configuration.hasStatement(
                "com.life.bank.palm.dao.community.mapper.CommentMapper.countByPostIds"));
    }

    private static void parse(Configuration configuration, String resource) throws Exception {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            new XMLMapperBuilder(input, configuration, resource,
                    configuration.getSqlFragments()).parse();
        }
    }

    @Test void shouldParseDurableDailyViewUniquenessAndCurrentCount() throws Exception {
        Configuration config = new Configuration(); parse(config, "mapper/CommunityPostViewMapper.xml");
        String name = "com.life.bank.palm.dao.community.mapper.CommunityPostViewMapper.";
        assertTrue(config.hasStatement(name + "insert"));
        assertTrue(config.getMappedStatement(name + "currentViewCount").getBoundSql(42L).getSql().contains("FOR UPDATE"));
    }

    @Test
    void shouldParseFollowOwnershipAndKeysetStatements() throws Exception {
        Configuration config = new Configuration();
        parse(config, "mapper/CommunityFollowMapper.xml"); parse(config, "mapper/CommunityPostMapper.xml");
        java.util.Map<String, Object> params = new java.util.HashMap<>();
        params.put("userId", 7); params.put("maxId", 100L); params.put("beforeTime", new java.util.Date());
        params.put("beforeId", 90L); params.put("limit", 11);
        String sql = config.getMappedStatement("com.life.bank.palm.dao.community.mapper.CommunityPostMapper.authorTimeline")
                .getBoundSql(params).getSql().replaceAll("\\s+", " ");
        assertTrue(sql.contains("id <= ?")); assertTrue(sql.contains("create_time < ?"));
        assertTrue(sql.contains("create_time = ? AND id < ?")); assertTrue(sql.contains("ORDER BY create_time DESC, id DESC"));
        assertTrue(config.hasStatement("com.life.bank.palm.dao.community.mapper.CommunityFollowMapper.bumpAuthorRevision"));
        String delete = config.getMappedStatement("com.life.bank.palm.dao.community.mapper.CommunityFollowMapper.unfollow")
                .getBoundSql(params).getSql();
        assertTrue(delete.contains("follower_id = ? AND followed_id = ?"));
    }
}
