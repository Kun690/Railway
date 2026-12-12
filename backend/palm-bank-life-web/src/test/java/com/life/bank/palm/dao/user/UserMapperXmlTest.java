package com.life.bank.palm.dao.user;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.executor.keygen.Jdbc3KeyGenerator;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserMapperXmlTest {

    @Test
    void registrationInsertShouldReturnGeneratedUserId() throws Exception {
        String resource = "mapper/UserMapper.xml";
        try (InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            Configuration configuration = new Configuration();
            new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();

            MappedStatement insert = configuration.getMappedStatement(
                    "com.life.bank.palm.dao.user.mapper.UserMapper.insertSelective");
            assertTrue(insert.getKeyGenerator() instanceof Jdbc3KeyGenerator);
            assertArrayEquals(new String[]{"id"}, insert.getKeyProperties());
        }
    }

    @Test
    void profileUpdateMustNotWriteBalanceOrCredentialFields() throws Exception {
        String resource = "mapper/UserMapper.xml";
        try (InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            Configuration configuration = new Configuration();
            new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();

            MappedStatement update = configuration.getMappedStatement(
                    "com.life.bank.palm.dao.user.mapper.UserMapper.updateProfileById");
            String sql = update.getBoundSql(new com.life.bank.palm.dao.user.pojo.UserPO())
                    .getSql().toLowerCase(java.util.Locale.ROOT);
            assertTrue(sql.contains("nickname"));
            assertTrue(sql.contains("school_name"));
            assertTrue(sql.contains("gender"));
            assertTrue(sql.contains("email"));
            assertFalse(sql.contains("balance"));
            assertFalse(sql.contains("password"));
            assertFalse(sql.contains("card_id"));
            assertFalse(sql.contains("phone"));
        }
    }
}
