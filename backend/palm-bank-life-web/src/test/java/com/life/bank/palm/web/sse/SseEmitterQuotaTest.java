package com.life.bank.palm.web.sse;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import okhttp3.Request;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class SseEmitterQuotaTest {

    @Mock
    private TradeBoardTaskService tradeBoardTaskService;
    @Mock
    private BenefitEntitlementService entitlementService;

    @AfterEach
    void clearUser() {
        RequestContextUtil.clearContext();
    }

    @Test
    void shouldNotConsumeQuotaWhenSseConnectionIsMissing() {
        initUser(901);
        SseEmitterService service = service();

        assertThrows(CommonBizException.class,
                () -> service.sendAndReceiveMessage(Collections.singletonList(message())));

        verify(entitlementService, never()).consumeOne(901);
    }

    @Test
    void shouldNotConsumeQuotaWhenMessagesAreInvalid() {
        initUser(902);
        SseEmitterService service = service();
        service.connect();
        try {
            assertThrows(CommonBizException.class,
                    () -> service.sendAndReceiveMessage(Collections.emptyList()));
            verify(entitlementService, never()).consumeOne(902);
        } finally {
            service.removeClient(null);
        }
    }

    @Test
    void shouldConsumeAfterLocalValidationAndBeforeExternalCall() {
        initUser(903);
        SseEmitterService service = service();
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "test-key");
        ReflectionTestUtils.setField(service, "deepSeekApiUrl", "http://127.0.0.1:1/chat");
        EventSource.Factory upstream = mock(EventSource.Factory.class);
        when(upstream.newEventSource(any(Request.class), any(EventSourceListener.class)))
                .thenReturn(mock(EventSource.class));
        ReflectionTestUtils.setField(service, "deepSeekEventSourceFactory", upstream);
        service.connect();
        try {
            service.sendAndReceiveMessage(Collections.singletonList(message()));
            verify(entitlementService).consumeOne(903);
        } finally {
            service.removeClient(null);
        }
    }

    private SseEmitterService service() {
        return new SseEmitterService(tradeBoardTaskService, entitlementService);
    }

    private void initUser(int userId) {
        UserPO user = new UserPO();
        user.setId(userId);
        RequestContextUtil.initUser(user);
    }

    private DeepSeekRequest.Message message() {
        DeepSeekRequest.Message message = new DeepSeekRequest.Message();
        message.setRole("user");
        message.setContent("hello");
        return message;
    }
}
