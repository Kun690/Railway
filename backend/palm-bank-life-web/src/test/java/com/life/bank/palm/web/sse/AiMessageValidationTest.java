package com.life.bank.palm.web.sse;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import okhttp3.Request;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import okio.Buffer;
import org.apache.commons.lang3.tuple.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Uses the real service and a mocked upstream factory: never calls a model or business database. */
@ExtendWith(MockitoExtension.class)
class AiMessageValidationTest {
    private static final int USER_ID = 812345;
    @Mock private TradeBoardTaskService tradeBoard;
    @Mock private BenefitEntitlementService quota;
    @Mock private EventSource.Factory upstream;
    private SseEmitterService service;

    @BeforeEach
    void setUp() {
        UserPO user = new UserPO(); user.setId(USER_ID); RequestContextUtil.initUser(user);
        service = new SseEmitterService(tradeBoard, quota);
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "dummy-local-test-key");
        ReflectionTestUtils.setField(service, "deepSeekEventSourceFactory", upstream);
        ReflectionTestUtils.setField(service, "deepSeekApiUrl", "http://127.0.0.1:1/never-called");
        service.connect();
    }

    @AfterEach
    void cleanUp() {
        service.removeClient(null);
        RequestContextUtil.clearContext();
    }

    static Stream<Arguments> invalidMessages() {
        List<DeepSeekRequest.Message> tooMany = new ArrayList<>(Collections.nCopies(33, message("user", "x")));
        List<DeepSeekRequest.Message> tooLongTotal = new ArrayList<>(Collections.nCopies(4, message("user", repeat("x", 8000))));
        tooLongTotal.add(message("user", "x"));
        return Stream.of(
                Arguments.of("null list", null),
                Arguments.of("empty list", Collections.emptyList()),
                Arguments.of("null element", Collections.singletonList(null)),
                Arguments.of("null content", Collections.singletonList(message("user", null))),
                Arguments.of("empty content", Collections.singletonList(message("user", ""))),
                Arguments.of("whitespace content", Collections.singletonList(message("user", " \t\r\n\u3000"))),
                Arguments.of("null role", Collections.singletonList(message(null, "hello"))),
                Arguments.of("empty role", Collections.singletonList(message("", "hello"))),
                Arguments.of("unsupported role", Collections.singletonList(message("tool", "hello"))),
                Arguments.of("wrong role case", Collections.singletonList(message("USER", "hello"))),
                Arguments.of("invalid history element", Arrays.asList(message("user", "hello"), null, message("user", "next"))),
                Arguments.of("too many messages", tooMany),
                Arguments.of("too long message", Collections.singletonList(message("user", repeat("x", 8001)))),
                Arguments.of("too long total", tooLongTotal));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidMessages")
    void rejectsInvalidMessagesBeforeQuotaOrUpstream(String scenario, List<DeepSeekRequest.Message> messages) {
        assertThrows(CommonBizException.class, () -> service.sendAndReceiveMessage(messages), scenario);
        verifyNoInteractions(quota, upstream);
    }

    static Stream<Arguments> validBoundaries() {
        return Stream.of(
                Arguments.of("message count at limit", Collections.nCopies(32, message("user", "x"))),
                Arguments.of("content at limit", Collections.singletonList(message("user", repeat("x", 8000)))),
                Arguments.of("total at limit", Collections.nCopies(4, message("user", repeat("x", 8000)))),
                Arguments.of("unicode code points", Collections.singletonList(message("user", repeat("\uD83D\uDE00", 8000)))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validBoundaries")
    void acceptsExactLimitsAndChargesOnlyOnce(String scenario, List<DeepSeekRequest.Message> messages) {
        stubUpstream();
        service.sendAndReceiveMessage(messages);
        InOrder order = inOrder(quota, upstream);
        order.verify(quota).consumeOne(USER_ID);
        order.verify(upstream).newEventSource(any(Request.class), any(EventSourceListener.class));
        verifyNoMoreInteractions(quota, upstream);
    }

    @Test
    void preservesSupportedConversationRolesAndContent() throws Exception {
        stubUpstream();
        List<DeepSeekRequest.Message> messages = Arrays.asList(message("system", "answer briefly"),
                message("user", "  hello\n"), message("assistant", "hi"), message("user", "next"));
        service.sendAndReceiveMessage(messages);
        JSONArray sent = sentMessages();
        assertEquals(4, sent.size());
        assertEquals("system", sent.getJSONObject(0).getString("role"));
        assertEquals("  hello\n", sent.getJSONObject(1).getString("content"));
        assertEquals("assistant", sent.getJSONObject(2).getString("role"));
        verify(quota).consumeOne(USER_ID);
    }

    @Test
    void stillAcceptsServerGeneratedDailyReconciliation() throws Exception {
        stubUpstream();
        when(tradeBoard.getDailyReconciliationResult(USER_ID)).thenReturn(
                new TradeBoardTaskService.ReconciliationResult(
                        Triple.of(new Date(0), new Date(86_399_999L), 0), Collections.emptyList()));
        service.calculateMyDailyTradeInfo();
        JSONArray sent = sentMessages();
        assertEquals(2, sent.size());
        assertEquals("system", sent.getJSONObject(0).getString("role"));
        assertEquals("user", sent.getJSONObject(1).getString("role"));
        assertTrue(sent.getJSONObject(1).getString("content").contains("总收入"));
        verify(quota).consumeOne(USER_ID);
    }

    @Test
    void rejectsMissingConfigurationWithoutCharging() {
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "");
        assertThrows(CommonBizException.class,
                () -> service.sendAndReceiveMessage(Collections.singletonList(message("user", "hello"))));
        verifyNoInteractions(quota, upstream);
    }

    @Test
    void neverStartsUpstreamWhenQuotaIsRejected() {
        doThrow(new CommonBizException("额度不足")).when(quota).consumeOne(USER_ID);
        assertThrows(CommonBizException.class,
                () -> service.sendAndReceiveMessage(Collections.singletonList(message("user", "hello"))));
        verify(quota).consumeOne(USER_ID);
        verifyNoInteractions(upstream);
    }

    private void stubUpstream() {
        when(upstream.newEventSource(any(Request.class), any(EventSourceListener.class)))
                .thenReturn(mock(EventSource.class));
    }

    private JSONArray sentMessages() throws Exception {
        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        verify(upstream).newEventSource(request.capture(), any(EventSourceListener.class));
        Buffer buffer = new Buffer(); request.getValue().body().writeTo(buffer);
        return JSON.parseObject(buffer.readUtf8()).getJSONArray("messages");
    }

    private static DeepSeekRequest.Message message(String role, String content) {
        DeepSeekRequest.Message message = new DeepSeekRequest.Message();
        message.setRole(role); message.setContent(content); return message;
    }

    private static String repeat(String value, int count) { return String.join("", Collections.nCopies(count, value)); }
}
