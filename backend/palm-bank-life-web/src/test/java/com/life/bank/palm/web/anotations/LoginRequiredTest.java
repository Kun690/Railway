package com.life.bank.palm.web.anotations;

import org.junit.jupiter.api.Test;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoginRequiredTest {

    @Test
    void shouldBeVisibleToRuntimeAuthenticationAspect() {
        Retention retention = LoginRequired.class.getAnnotation(Retention.class);
        assertEquals(RetentionPolicy.RUNTIME, retention.value());
    }
}
