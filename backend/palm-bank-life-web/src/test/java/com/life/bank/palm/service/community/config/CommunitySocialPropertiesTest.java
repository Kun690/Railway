package com.life.bank.palm.service.community.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CommunitySocialPropertiesTest {
    @Test void defaultsAndJitterStayInBoundedRanges() {
        CommunitySocialProperties properties = new CommunitySocialProperties(); properties.validate();
        for (int i = 0; i < 100; i++) {
            int timeline = properties.timelineTtlWithJitter(), follows = properties.followingSetTtlWithJitter();
            assertTrue(timeline >= 120 && timeline <= 144); assertTrue(follows >= 300 && follows <= 360);
        }
    }
    @Test void unsafeCapacitiesAndTtlsAreRejected() {
        CommunitySocialProperties properties = new CommunitySocialProperties();
        properties.setMaxFollowing(201); assertThrows(IllegalStateException.class, properties::validate);
        properties.setMaxFollowing(200); properties.setTimelineCapacity(0);
        assertThrows(IllegalStateException.class, properties::validate);
        properties.setTimelineCapacity(500); properties.setFollowingSetTtlSeconds(0);
        assertThrows(IllegalStateException.class, properties::validate);
        properties.setFollowingSetTtlSeconds(300); properties.setTimelineTtlSeconds(3601);
        assertThrows(IllegalStateException.class, properties::validate);
    }
    @Test void supportedOverridesAreAccepted() {
        CommunitySocialProperties properties = new CommunitySocialProperties();
        properties.setMaxFollowing(20); properties.setTimelineCapacity(40);
        properties.setTimelineTtlSeconds(1); properties.setFollowingSetTtlSeconds(1); properties.validate();
        assertEquals(1, properties.timelineTtlWithJitter()); assertEquals(1, properties.followingSetTtlWithJitter());
    }
}
