import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.trade.TradeServiceReconciliationService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.sse.SseEmitterService;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import okhttp3.Request;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Collections;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Post-fix learning probe: no Spring context, real Redis, database, HTTP or model call. */
public class ReviewBoundaryProbe {
    public static void main(String[] args) throws Exception {
        malformedAiMessage("NULL_ELEMENT", null);
        DeepSeekRequest.Message empty = new DeepSeekRequest.Message();
        empty.setRole("user"); empty.setContent("   ");
        malformedAiMessage("EMPTY_CONTENT", empty);
        concurrentTradeTokens();
        System.out.println("REGRESSION_FIXED=true (isolated probe; see formal tests for full coverage)");
    }

    private static void malformedAiMessage(String label, DeepSeekRequest.Message message) {
        BenefitEntitlementService quota = mock(BenefitEntitlementService.class);
        AtomicInteger consumed = new AtomicInteger();
        doAnswer(call -> { consumed.incrementAndGet(); return null; }).when(quota).consumeOne(anyInt());
        EventSource.Factory upstream = mock(EventSource.Factory.class);
        when(upstream.newEventSource(any(Request.class), any(EventSourceListener.class)))
                .thenReturn(mock(EventSource.class));
        SseEmitterService service = new SseEmitterService(mock(TradeBoardTaskService.class), quota);
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "dummy-key-for-local-mock-only");
        ReflectionTestUtils.setField(service, "deepSeekApiUrl", "http://127.0.0.1:1/never-called");
        ReflectionTestUtils.setField(service, "deepSeekEventSourceFactory", upstream);
        initUser(812345);
        service.connect();
        try {
            try {
                service.sendAndReceiveMessage(Collections.singletonList(message));
                throw new AssertionError("Invalid message was accepted");
            } catch (CommonBizException expected) {
                if (consumed.get() != 0) throw new AssertionError("Invalid message consumed quota");
                verifyNoInteractions(quota, upstream);
                System.out.println("AI_" + label + "_REJECTED_WITHOUT_QUOTA=true");
            }
        } finally {
            service.removeClient(null);
            RequestContextUtil.clearContext();
        }
    }

    @SuppressWarnings("unchecked")
    private static void concurrentTradeTokens() throws Exception {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        RedissonClient redis = mock(RedissonClient.class);
        RBucket<Long> bucket = mock(RBucket.class);
        when(redis.<Long>getBucket(anyString())).thenReturn(bucket);
        AtomicReference<Long> stored = new AtomicReference<>();
        CountDownLatch bothReadEmpty = new CountDownLatch(2);
        when(bucket.get()).thenAnswer(call -> {
            Long snapshot = stored.get();
            bothReadEmpty.countDown();
            if (!bothReadEmpty.await(5, TimeUnit.SECONDS)) throw new AssertionError("Probe synchronization timed out");
            return snapshot;
        });
        when(bucket.trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES)))
                .thenAnswer(call -> stored.compareAndSet(null, call.getArgument(0)));
        TradeServiceReconciliationService service = new TradeServiceReconciliationService();
        ReflectionTestUtils.setField(service, "redissonClient", redis);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        Callable<Long> task = () -> {
            initUser(812346);
            try { return service.getTradeCode(); } finally { RequestContextUtil.clearContext(); }
        };
        try {
            Future<Long> first = workers.submit(task);
            Future<Long> second = workers.submit(task);
            Long a = first.get(10, TimeUnit.SECONDS), b = second.get(10, TimeUnit.SECONDS);
            boolean same = a.equals(b) && a.equals(stored.get());
            System.out.println("TRADE_TOKEN_CONCURRENT_SAME_VALID=" + same);
            verify(bucket, never()).set(anyLong(), anyLong(), any(TimeUnit.class));
            if (!same) throw new AssertionError("Concurrent token results do not match stored value");
        } finally {
            workers.shutdownNow();
        }
    }

    private static void initUser(int id) {
        UserPO user = new UserPO(); user.setId(id); RequestContextUtil.initUser(user);
    }
}
