package com.life.bank.palm.web.interceptor;

import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.util.RequestTraceUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebUserRequestContextInterceptorTest {

    private final WebUserRequestContextInterceptor interceptor = new WebUserRequestContextInterceptor();

    @AfterEach
    void clearContext() {
        RequestContextUtil.clearContext();
        RequestTraceUtil.clear();
    }

    @Test
    void shouldGenerateRequestIdAndReturnItInResponseHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, new Object()));

        String requestId = response.getHeader(RequestTraceUtil.REQUEST_ID_HEADER);
        assertNotNull(requestId);
        assertTrue(requestId.matches("[a-f0-9]{32}"));
        assertEquals(requestId, RequestTraceUtil.currentRequestId());
    }

    @Test
    void shouldReuseSafeCallerRequestId() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/trade");
        request.addHeader(RequestTraceUtil.REQUEST_ID_HEADER, "gateway-request_123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());

        assertEquals("gateway-request_123", response.getHeader(RequestTraceUtil.REQUEST_ID_HEADER));
        assertEquals("gateway-request_123", RequestTraceUtil.currentRequestId());
    }

    @Test
    void shouldReplaceUnsafeCallerRequestId() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/community");
        request.addHeader(RequestTraceUtil.REQUEST_ID_HEADER, "unsafe\nrequest-id");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());

        String actual = response.getHeader(RequestTraceUtil.REQUEST_ID_HEADER);
        assertNotEquals("unsafe\nrequest-id", actual);
        assertTrue(actual.matches("[a-f0-9]{32}"));
    }

    @Test
    void shouldClearUserAndTraceContextWhenAsyncHandlingStarts() {
        UserPO user = new UserPO();
        user.setId(1001);
        RequestContextUtil.initUser(user);
        RequestTraceUtil.bind("request-before-async");

        interceptor.afterConcurrentHandlingStarted(
                new MockHttpServletRequest(), new MockHttpServletResponse(), new Object());

        assertNull(RequestContextUtil.getCurrentUserId());
        assertNull(RequestTraceUtil.currentRequestId());
    }
}
