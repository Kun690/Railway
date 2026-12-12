package com.life.bank.palm.web.controller.comunity;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PathVariable;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommunityControllerMappingTest {

    @Test
    void shouldBindCommentAndReplyPathVariablesToUriTemplateNames() throws Exception {
        assertPathVariable("commentList", new Class<?>[]{String.class, Integer.class, Integer.class},
                0, "postId");
        assertPathVariable("replyList", new Class<?>[]{Integer.class, Integer.class, Integer.class},
                0, "commentId");
    }

    private void assertPathVariable(String methodName, Class<?>[] parameterTypes,
                                    int parameterIndex, String expectedName) throws Exception {
        Method method = CommunityController.class.getMethod(methodName, parameterTypes);
        for (Annotation annotation : method.getParameterAnnotations()[parameterIndex]) {
            if (annotation instanceof PathVariable) {
                assertEquals(expectedName, ((PathVariable) annotation).value());
                return;
            }
        }
        throw new AssertionError("参数缺少 @PathVariable: " + methodName);
    }

    @Test void bothViewEntriesRequireLoginAndShareTheGuardedService() throws Exception {
        for (String method : new String[]{"recordView", "effectiveView"}) {
            org.junit.jupiter.api.Assertions.assertNotNull(CommunityController.class.getMethod(method, Long.class)
                    .getAnnotation(com.life.bank.palm.web.anotations.LoginRequired.class));
            assertPathVariable(method, new Class<?>[]{Long.class}, 0, "postId");
        }
    }
}
