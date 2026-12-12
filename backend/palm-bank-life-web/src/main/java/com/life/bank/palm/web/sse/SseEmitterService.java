package com.life.bank.palm.web.sse;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import com.life.bank.palm.web.sse.bo.SseEmitterUTF8;
import com.life.bank.palm.web.sse.constant.SseEmitterConstant;
import com.life.bank.palm.web.util.RequestTraceUtil;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import okhttp3.sse.EventSources;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 维护者：lkl
 * @description ：sse链接维护
 * @date ：2024/05/12 17:13
 */

@Service
@Slf4j
public class SseEmitterService {

    private static final int MAX_MESSAGES = 32;
    private static final int MAX_MESSAGE_CODE_POINTS = 8000;
    private static final int MAX_TOTAL_CODE_POINTS = 32000;

    private static final Map<String, SseEmitterUTF8> SSE_CACHE = new ConcurrentHashMap<>();
    private static final Map<SseEmitterUTF8, SseConnectionContext> SSE_CONNECTION_CONTEXTS = new ConcurrentHashMap<>();
    private static final Map<Integer, ActiveAiRequest> AI_REQUEST_CACHE = new ConcurrentHashMap<>();

    private final TradeBoardTaskService tradeBoardTaskService;
    private final BenefitEntitlementService entitlementService;

    public SseEmitterService(TradeBoardTaskService tradeBoardTaskService,
                             BenefitEntitlementService entitlementService) {
        this.tradeBoardTaskService = tradeBoardTaskService;
        this.entitlementService = entitlementService;
    }

    @Value("${deepseek.api-key}")
    private String deepSeekApiKey;

    @Value("${deepseek.api-url:https://api.deepseek.com/chat/completions}")
    private String deepSeekApiUrl;

    private final OkHttpClient deepSeekHttpClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(50, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .build();

    private final EventSource.Factory deepSeekEventSourceFactory = EventSources.createFactory(deepSeekHttpClient);


    public void calculateMyDailyTradeInfo() {
        Integer userId = RequestContextUtil.getCurrentUserId();
        checkUserAndSseConnection(userId);
        TradeBoardTaskService.ReconciliationResult result = tradeBoardTaskService.getDailyReconciliationResult(userId);
        List<DeepSeekRequest.Message> messages = DailyReconciliationPromptBuilder.build(userId, result);
        sendAndReceiveMessage(messages);
    }

    /**
     * 创建连接sse
     *
     */
    private final Object[] streamLocks = java.util.stream.IntStream.range(0,64)
            .mapToObj(i -> new Object()).toArray();
    private Object streamLock() { return streamLocks[Math.floorMod(RequestContextUtil.getCurrentUserId(),streamLocks.length)]; }

    public SseEmitter connect() { return openConnection(null); }
    public SseEmitter connect(RailStreamBinding binding) {
        synchronized (streamLock()) {
            cancelAiRequest(RequestContextUtil.getCurrentUserId(), "SCOPE_CHANGED");
            return openConnection(binding);
        }
    }

    private SseEmitter openConnection(RailStreamBinding binding) {

        String clientId = String.valueOf(RequestContextUtil.getCurrentUserId());
        SseEmitterUTF8 sseEmitter = new SseEmitterUTF8(0L);
        SseConnectionContext connectionContext = new SseConnectionContext(
                RequestTraceUtil.newRequestId(), RequestTraceUtil.currentRequestId(), clientId,
                System.nanoTime(), sseEmitter);
        connectionContext.binding = binding;
        SSE_CONNECTION_CONTEXTS.put(sseEmitter, connectionContext);
        try {
            sseEmitter.send(SseEmitter.event().comment("创建连接成功 !!!"));
        } catch (IOException e) {
            finishSseConnection(connectionContext, "INITIAL_SEND_FAILED", e);
            log.error("SSE初始消息发送失败，clientId={}", clientId, e);
        }
        sseEmitter.onCompletion(() -> {
            finishSseConnection(connectionContext, "COMPLETED", null);
            removeDisconnectedClient(clientId, sseEmitter, "SSE_COMPLETED");
        });
        sseEmitter.onTimeout(() -> {
            finishSseConnection(connectionContext, "TIMEOUT", null);
            removeDisconnectedClient(clientId, sseEmitter, "SSE_TIMEOUT");
        });
        sseEmitter.onError((throwable) -> {
            finishSseConnection(connectionContext, "ERROR", throwable);
            removeDisconnectedClient(clientId, sseEmitter, "SSE_ERROR");
        });
        SseEmitterUTF8 previousEmitter = SSE_CACHE.put(clientId, sseEmitter);
        if (previousEmitter != null) {
            SseConnectionContext previousContext = SSE_CONNECTION_CONTEXTS.get(previousEmitter);
            finishSseConnection(previousContext, "REPLACED", null);
            previousEmitter.complete();
        }

        log.info("sse_connection_opened connectionId={}, traceId={}, clientId={}, activeConnections={}",
                connectionContext.connectionId, connectionContext.traceId, clientId, SSE_CACHE.size());
        return sseEmitter;
    }

    public void removeClient(String clientId) {
        if (StringUtils.isBlank(clientId)) {
            clientId = String.valueOf(RequestContextUtil.getCurrentUserId());
        }
        SseEmitterUTF8 emitter = SSE_CACHE.remove(clientId);
        if (emitter != null) {
            finishSseConnection(SSE_CONNECTION_CONTEXTS.get(emitter), "CLIENT_DISCONNECT", null);
            emitter.complete();
        }
        cancelAiRequest(parseClientId(clientId), "SSE_CLIENT_DISCONNECT");
    }

    public void disconnect(RailStreamBinding binding) {
        synchronized (streamLock()) {
            String key = String.valueOf(RequestContextUtil.getCurrentUserId());
            SseEmitterUTF8 emitter = SSE_CACHE.get(key);
            SseConnectionContext context = emitter == null ? null : SSE_CONNECTION_CONTEXTS.get(emitter);
            if (context != null && binding.matches(context.binding)) removeClient(key);
        }
    }

    public void sendAndReceiveMessage(List<DeepSeekRequest.Message> messages) { start(messages,null); }
    public void sendAndReceiveMessage(List<DeepSeekRequest.Message> messages, RailStreamBinding binding) {
        synchronized (streamLock()) { start(messages,binding); }
    }

    private void start(List<DeepSeekRequest.Message> messages, RailStreamBinding binding) {

        Integer userId = RequestContextUtil.getCurrentUserId();
        checkUserAndSseConnection(userId);
        List<DeepSeekRequest.Message> validatedMessages = validateAndCopyMessages(messages);
        if (StringUtils.isBlank(deepSeekApiKey)) {
            throw new CommonBizException("未配置 DeepSeek API Key");
        }

        // 登录、入参、SSE 和本地模型配置均验证完成后才扣减；扣减成功后外部失败不退款。
        SseEmitterUTF8 recipient = SSE_CACHE.get(String.valueOf(userId));
        SseConnectionContext context = recipient == null ? null : SSE_CONNECTION_CONTEXTS.get(recipient);
        if (binding == null) entitlementService.consumeOne(userId);
        else {
            if (context == null || !binding.matches(context.binding) || !binding.valid())
                throw new CommonBizException("工作范围或连接已变更，请重新连接");
            entitlementService.consumeInProject(userId,binding.project);
        }

        String aiRequestId = RequestTraceUtil.newRequestId();
        String parentTraceId = RequestTraceUtil.currentRequestId();
        ActiveAiRequest activeRequest = new ActiveAiRequest(
                aiRequestId, parentTraceId, userId, System.nanoTime());

        DeepSeekRequest deepSeekRequest = new DeepSeekRequest();
        deepSeekRequest.setMessages(validatedMessages);

        RequestBody body = RequestBody.create(okhttp3.MediaType.parse("application/json"), JSON.toJSONString(deepSeekRequest));
        Request request = new Request.Builder()
                .url(deepSeekApiUrl)
                .method("POST", body)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .addHeader("Authorization", "Bearer " + deepSeekApiKey)
                .addHeader(RequestTraceUtil.REQUEST_ID_HEADER, aiRequestId)
                .build();

        EventSourceListener listener = new EventSourceListener() {
            @Override
            public void onOpen(@NotNull EventSource eventSource, @NotNull Response response) {
                super.onOpen(eventSource, response);
                log.info("ai_request_opened aiRequestId={}, traceId={}, userId={}, messageCount={}, upstreamStatus={}",
                        aiRequestId, parentTraceId, userId, validatedMessages.size(), response.code());
            }

            @Override
            public void onEvent(@NotNull EventSource eventSource, @Nullable String id, @Nullable String type, @NotNull String data) {
                super.onEvent(eventSource, id, type, data);
                if (AI_REQUEST_CACHE.get(userId) != activeRequest) {
                    return;
                }
                if (binding != null && (!binding.valid() || SSE_CACHE.get(String.valueOf(userId)) != recipient)) {
                    eventSource.cancel();
                    recipient.complete();
                    return;
                }
                if ("[DONE]".equals(data)) {
                    activeRequest.markModelDone();
                }
                deliver(data,userId,recipient);
            }

            @Override
            public void onClosed(@NotNull EventSource eventSource) {
                super.onClosed(eventSource);
                AI_REQUEST_CACHE.remove(userId, activeRequest);
                finishAiRequest(activeRequest,
                        activeRequest.isModelDone() ? "MODEL_DONE" : "UPSTREAM_CLOSED", null, null);
            }

            @Override
            public void onFailure(@NotNull EventSource eventSource, @Nullable Throwable t, @Nullable Response response) {
                super.onFailure(eventSource, t, response);
                boolean removed = AI_REQUEST_CACHE.remove(userId, activeRequest);
                Integer statusCode = response == null ? null : response.code();
                finishAiRequest(activeRequest, "UPSTREAM_FAILURE", statusCode, t);
                if (removed && !activeRequest.isCancellationRequested()) {
                    if (binding == null || binding.valid()) sendModelFailureMessage(userId, recipient);
                }
            }
        };

        cancelAiRequest(userId, "REPLACED_BY_NEW_REQUEST");
        AI_REQUEST_CACHE.put(userId, activeRequest);
        try {
            EventSource eventSource = deepSeekEventSourceFactory.newEventSource(request, listener);
            if (activeRequest.attach(eventSource)) {
                eventSource.cancel();
            }
        } catch (RuntimeException ex) {
            AI_REQUEST_CACHE.remove(userId, activeRequest);
            finishAiRequest(activeRequest, "START_FAILED", null, ex);
            if (binding == null || binding.valid()) sendModelFailureMessage(userId, recipient);
            throw ex;
        }
    }

    /** Validate every message before charging; copy the validated payload without changing user text. */
    private List<DeepSeekRequest.Message> validateAndCopyMessages(List<DeepSeekRequest.Message> messages) {
        if (messages == null || messages.isEmpty()) {
            throw new CommonBizException("大模型请求消息不能为空");
        }
        if (messages.size() > MAX_MESSAGES) {
            throw new CommonBizException("一次最多提交32条对话消息");
        }
        int totalCodePoints = 0;
        List<DeepSeekRequest.Message> validated = new ArrayList<>(messages.size());
        for (DeepSeekRequest.Message message : messages) {
            if (message == null || StringUtils.isBlank(message.getContent())) {
                throw new CommonBizException("每条对话消息的内容不能为空");
            }
            String role = message.getRole();
            // Keep the supported conversation contract, including server-generated reconciliation prompts.
            if (!"user".equals(role) && !"assistant".equals(role) && !"system".equals(role)) {
                throw new CommonBizException("对话消息角色不合法");
            }
            String content = message.getContent();
            int codePoints = content.codePointCount(0, content.length());
            if (codePoints > MAX_MESSAGE_CODE_POINTS) {
                throw new CommonBizException("单条对话消息不能超过8000个字符");
            }
            totalCodePoints += codePoints;
            if (totalCodePoints > MAX_TOTAL_CODE_POINTS) {
                throw new CommonBizException("对话消息总长度不能超过32000个字符");
            }
            DeepSeekRequest.Message copy = new DeepSeekRequest.Message();
            copy.setRole(role);
            copy.setContent(content);
            validated.add(copy);
        }
        return validated;
    }

    /**
     * 实际发送消息
     */
    public void sendMessage(Object data, Integer userId) {
        if (userId == null || data == null || !SSE_CACHE.containsKey(String.valueOf(userId))) {
            return;
        }

        SseEmitterUTF8 sseEmitter = SSE_CACHE.get(String.valueOf(userId));

        deliver(data,userId,sseEmitter);
    }

    private void deliver(Object data, Integer userId, SseEmitterUTF8 sseEmitter) {
        if (sseEmitter == null || SSE_CACHE.get(String.valueOf(userId)) != sseEmitter) return;
        SseEmitter.SseEventBuilder message = SseEmitter.event().name(SseEmitterConstant.VOLUME_OVERVIEW).data(data, MediaType.APPLICATION_JSON);
        boolean sendResult = sendMessageWithRetry(sseEmitter, userId, message);
        if (!sendResult) {
            if (SSE_CACHE.remove(String.valueOf(userId), sseEmitter)) {
                finishSseConnection(SSE_CONNECTION_CONTEXTS.get(sseEmitter), "SEND_FAILED", null);
                cancelAiRequest(userId, "SSE_SEND_FAILED");
            }
        }
    }

    private void checkUserAndSseConnection(Integer userId) {
        if (userId == null) {
            throw new CommonBizException("用户信息不存在，请重新登录");
        }
        if (!SSE_CACHE.containsKey(String.valueOf(userId))) {
            throw new CommonBizException("SSE 连接不存在，请先建立连接");
        }
    }

    private void removeDisconnectedClient(String clientId, SseEmitterUTF8 emitter, String aiEndReason) {
        if (SSE_CACHE.remove(clientId, emitter)) {
            cancelAiRequest(parseClientId(clientId), aiEndReason);
        }
    }

    private void cancelAiRequest(Integer userId, String reason) {
        if (userId == null) {
            return;
        }
        ActiveAiRequest activeRequest = AI_REQUEST_CACHE.remove(userId);
        if (activeRequest == null) {
            return;
        }
        EventSource eventSource = activeRequest.requestCancellation();
        finishAiRequest(activeRequest, reason, null, null);
        if (eventSource != null) {
            eventSource.cancel();
        }
    }

    private void finishSseConnection(SseConnectionContext context, String reason, Throwable throwable) {
        if (context == null || !context.finished.compareAndSet(false, true)) {
            return;
        }
        SSE_CONNECTION_CONTEXTS.remove(context.emitter, context);
        long durationMillis = elapsedMillis(context.startedAtNanos);
        if (throwable == null) {
            log.info("sse_connection_ended connectionId={}, traceId={}, clientId={}, reason={}, durationMs={}",
                    context.connectionId, context.traceId, context.clientId, reason, durationMillis);
        } else {
            log.error("sse_connection_ended connectionId={}, traceId={}, clientId={}, reason={}, durationMs={}",
                    context.connectionId, context.traceId, context.clientId, reason, durationMillis, throwable);
        }
    }

    private void finishAiRequest(ActiveAiRequest request, String reason, Integer upstreamStatus, Throwable throwable) {
        if (!request.finished.compareAndSet(false, true)) {
            return;
        }
        long durationMillis = elapsedMillis(request.startedAtNanos);
        if (throwable == null) {
            log.info("ai_request_finished aiRequestId={}, traceId={}, userId={}, reason={}, upstreamStatus={}, durationMs={}",
                    request.requestId, request.traceId, request.userId, reason, upstreamStatus, durationMillis);
        } else {
            log.error("ai_request_finished aiRequestId={}, traceId={}, userId={}, reason={}, upstreamStatus={}, durationMs={}",
                    request.requestId, request.traceId, request.userId, reason, upstreamStatus, durationMillis, throwable);
        }
    }

    private long elapsedMillis(long startedAtNanos) {
        return Math.max(0L, (System.nanoTime() - startedAtNanos) / 1_000_000L);
    }

    /**
     * 使用与 DeepSeek 流式响应相同的数据结构通知现有前端，避免请求失败后页面一直空白。
     */
    private void sendModelFailureMessage(Integer userId, SseEmitterUTF8 recipient) {
        Map<String, Object> delta = new HashMap<>();
        delta.put("content", "大模型服务暂时不可用，请稍后重试。");
        Map<String, Object> choice = new HashMap<>();
        choice.put("delta", delta);
        Map<String, Object> payload = new HashMap<>();
        payload.put("choices", Collections.singletonList(choice));
        deliver(JSON.toJSONString(payload),userId,recipient);
        deliver("[DONE]",userId,recipient);
    }

    private Integer parseClientId(String clientId) {
        if (StringUtils.isBlank(clientId) || "null".equals(clientId)) {
            return null;
        }
        try {
            return Integer.valueOf(clientId);
        } catch (NumberFormatException ex) {
            log.warn("无法解析SSE客户端ID: {}", clientId);
            return null;
        }
    }


    private boolean sendMessageWithRetry(SseEmitterUTF8 sseEmitter, Integer userId, SseEmitter.SseEventBuilder message) {
        for (int i = 0; i < 3; i++) {
            try {
                sseEmitter.send(message);
            } catch (Exception ex) {
                log.error("向客户端{} 第{}次消息重推失败", userId, i + 1, ex);
                continue;
            }
            log.info("向客户端{} 第{}次消息推送成功", userId, i + 1);
            return true;
        }
        return false;
    }

    private static final class SseConnectionContext {
        private final String connectionId;
        private final String traceId;
        private final String clientId;
        private final long startedAtNanos;
        private final SseEmitterUTF8 emitter;
        private RailStreamBinding binding;
        private final AtomicBoolean finished = new AtomicBoolean(false);

        private SseConnectionContext(String connectionId, String traceId, String clientId,
                                     long startedAtNanos, SseEmitterUTF8 emitter) {
            this.connectionId = connectionId;
            this.traceId = traceId;
            this.clientId = clientId;
            this.startedAtNanos = startedAtNanos;
            this.emitter = emitter;
        }
    }

    private static final class ActiveAiRequest {
        private final String requestId;
        private final String traceId;
        private final Integer userId;
        private final long startedAtNanos;
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private final AtomicBoolean modelDone = new AtomicBoolean(false);
        private boolean cancellationRequested;
        private EventSource eventSource;

        private ActiveAiRequest(String requestId, String traceId, Integer userId, long startedAtNanos) {
            this.requestId = requestId;
            this.traceId = traceId;
            this.userId = userId;
            this.startedAtNanos = startedAtNanos;
        }

        private synchronized boolean attach(EventSource eventSource) {
            this.eventSource = eventSource;
            return cancellationRequested;
        }

        private synchronized EventSource requestCancellation() {
            cancellationRequested = true;
            return eventSource;
        }

        private synchronized boolean isCancellationRequested() {
            return cancellationRequested;
        }

        private void markModelDone() {
            modelDone.set(true);
        }

        private boolean isModelDone() {
            return modelDone.get();
        }
    }
}

