package com.life.bank.palm.dao.benefit;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class BenefitMapperXmlTest {

    @Test
    void shouldParseAllBenefitMapperXmlFiles() throws Exception {
        parse("mapper/AiBenefitActivityMapper.xml");
        parse("mapper/AiBenefitClaimMapper.xml");
        parse("mapper/UserAiEntitlementMapper.xml");
    }

    private void parse(String resource) throws Exception {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            Configuration configuration = new Configuration();
            new XMLMapperBuilder(input, configuration, resource,
                    configuration.getSqlFragments()).parse();
        }
    }
}
