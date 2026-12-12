package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TradeServiceReconciliationServiceTest {

    private static final long TOKEN = 123L;

    @Mock
    private UserMapper userMapper;
    @Mock
    private TradeRecordMapper recordMapper;
    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RBucket<Long> tokenBucket;
    @Mock
    private RLock payerLock;
    @Mock
    private RLock payeeLock;

    private TradeServiceReconciliationService service;

    @BeforeEach
    void setUp() throws InterruptedException {
        service = new TradeServiceReconciliationService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "recordMapper", recordMapper);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);

        UserPO currentUser = user(1, "payer-card");
        RequestContextUtil.initUser(currentUser);
    }

    private void stubTokenAndAccountLocks() throws InterruptedException {
        when(redissonClient.<Long>getBucket("trade:token:1")).thenReturn(tokenBucket);
        when(tokenBucket.get()).thenReturn(TOKEN);
        when(redissonClient.getLock("lock:account:1")).thenReturn(payerLock);
        when(redissonClient.getLock("lock:account:2")).thenReturn(payeeLock);
        when(payerLock.tryLock(2L, 10L, TimeUnit.SECONDS)).thenReturn(true);
        when(payeeLock.tryLock(2L, 10L, TimeUnit.SECONDS)).thenReturn(true);
        when(payerLock.isHeldByCurrentThread()).thenReturn(true);
        when(payeeLock.isHeldByCurrentThread()).thenReturn(true);
    }

    private void stubTransferAccounts() {
        when(userMapper.selectOneByIdAndIsDelete(1, 0)).thenReturn(user(1, "payer-card"));
        when(userMapper.selectOneByIdAndIsDelete(2, 0)).thenReturn(user(2, "payee-card"));
    }

    @AfterEach
    void tearDown() {
        RequestContextUtil.clearContext();
    }

    @Test
    void shouldTransferUsingOrderedLocksAndDatabaseBalanceUpdates() throws Exception {
        stubTokenAndAccountLocks();
        stubTransferAccounts();
        when(userMapper.decreaseBalanceIfSufficient(1, new BigDecimal("10.00"))).thenReturn(1);
        when(userMapper.increaseBalance(2, new BigDecimal("10.00"))).thenReturn(1);
        when(recordMapper.insertSelective(any(TradeRecordPO.class))).thenReturn(1);
        TradeRecordPO request = transferRequest();

        assertTrue(service.doTrade(TOKEN, request));

        assertEquals("123", request.getRequestNo());
        assertEquals(1, request.getPayUserId());
        assertEquals("10.00", request.getAmount());
        InOrder lockOrder = inOrder(redissonClient);
        lockOrder.verify(redissonClient).getLock("lock:account:1");
        lockOrder.verify(redissonClient).getLock("lock:account:2");
        verify(userMapper).decreaseBalanceIfSufficient(1, new BigDecimal("10.00"));
        verify(userMapper).increaseBalance(2, new BigDecimal("10.00"));
        verify(recordMapper).insertSelective(request);
        verify(tokenBucket).compareAndSet(TOKEN, null);
    }

    @Test
    void shouldStopBeforeCreditAndRecordWhenBalanceIsInsufficient() throws Exception {
        stubTokenAndAccountLocks();
        stubTransferAccounts();
        when(userMapper.decreaseBalanceIfSufficient(1, new BigDecimal("10.00"))).thenReturn(0);

        assertThrows(CommonBizException.class, () -> service.doTrade(TOKEN, transferRequest()));

        verify(userMapper, never()).increaseBalance(any(), any(BigDecimal.class));
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
        verify(tokenBucket, never()).compareAndSet(any(), any());
    }

    @Test
    void shouldKeepAccountLocksUntilTransactionCompletion() throws Exception {
        stubTokenAndAccountLocks();
        stubTransferAccounts();
        when(userMapper.decreaseBalanceIfSufficient(1, new BigDecimal("10.00"))).thenReturn(1);
        when(userMapper.increaseBalance(2, new BigDecimal("10.00"))).thenReturn(1);
        when(recordMapper.insertSelective(any(TradeRecordPO.class))).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertTrue(service.doTrade(TOKEN, transferRequest()));
            verify(payerLock, never()).unlock();
            verify(payeeLock, never()).unlock();

            List<TransactionSynchronization> synchronizations = new ArrayList<>(
                    TransactionSynchronizationManager.getSynchronizations());
            synchronizations.forEach(TransactionSynchronization::afterCommit);
            verify(tokenBucket).compareAndSet(TOKEN, null);
            verify(payerLock, never()).unlock();

            synchronizations.forEach(synchronization ->
                    synchronization.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
            verify(payeeLock).unlock();
            verify(payerLock).unlock();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"compareAndSet", "getBucket"})
    void shouldKeepCommittedSuccessWhenRedisTokenCleanupFails(String failurePoint) throws Exception {
        stubTokenAndAccountLocks();
        stubTransferAccounts();
        when(userMapper.decreaseBalanceIfSufficient(1, new BigDecimal("10.00"))).thenReturn(1);
        when(userMapper.increaseBalance(2, new BigDecimal("10.00"))).thenReturn(1);
        when(recordMapper.insertSelective(any(TradeRecordPO.class))).thenReturn(1);
        if ("getBucket".equals(failurePoint)) {
            when(redissonClient.<Long>getBucket("trade:token:1"))
                    .thenReturn(tokenBucket).thenThrow(new IllegalStateException("simulated Redis failure"));
        } else {
            when(tokenBucket.compareAndSet(TOKEN, null))
                    .thenThrow(new IllegalStateException("simulated Redis failure"));
        }
        AtomicBoolean committed = new AtomicBoolean();
        AtomicBoolean rolledBack = new AtomicBoolean();

        Boolean result = transactionTemplate(committed, rolledBack)
                .execute(status -> service.doTrade(TOKEN, transferRequest()));

        assertEquals(Boolean.TRUE, result);
        assertTrue(committed.get());
        assertFalse(rolledBack.get());
        verify(recordMapper).insertSelective(any(TradeRecordPO.class));
        verify(payerLock).unlock();
        verify(payeeLock).unlock();
        // 相同业务号重试仍走 DB 幂等，不重复变更余额。
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(savedTransfer());
        assertTrue(service.doTrade(TOKEN, transferRequest()));
        verify(userMapper).decreaseBalanceIfSufficient(1, new BigDecimal("10.00"));
        verify(userMapper).increaseBalance(2, new BigDecimal("10.00"));
    }

    @Test
    void shouldNotClearTradeTokenWhenTransactionRollsBack() throws Exception {
        stubTokenAndAccountLocks();
        stubTransferAccounts();
        when(userMapper.decreaseBalanceIfSufficient(1, new BigDecimal("10.00"))).thenReturn(1);
        when(userMapper.increaseBalance(2, new BigDecimal("10.00"))).thenReturn(1);
        when(recordMapper.insertSelective(any(TradeRecordPO.class))).thenReturn(1);
        AtomicBoolean committed = new AtomicBoolean();
        AtomicBoolean rolledBack = new AtomicBoolean();

        assertThrows(IllegalStateException.class, () -> transactionTemplate(committed, rolledBack)
                .execute(status -> {
                    service.doTrade(TOKEN, transferRequest());
                    throw new IllegalStateException("simulated rollback before commit");
                }));

        assertFalse(committed.get());
        assertTrue(rolledBack.get());
        verify(tokenBucket, never()).compareAndSet(any(), any());
        verify(payerLock).unlock();
        verify(payeeLock).unlock();
    }

    private TransactionTemplate transactionTemplate(AtomicBoolean committed, AtomicBoolean rolledBack) {
        // 模拟资源提交，使用真实 Spring 提交/回调顺序，不连接业务数据库。
        return new TransactionTemplate(new AbstractPlatformTransactionManager() {
            @Override protected Object doGetTransaction() { return new Object(); }
            @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
            @Override protected void doCommit(DefaultTransactionStatus status) { committed.set(true); }
            @Override protected void doRollback(DefaultTransactionStatus status) { rolledBack.set(true); }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"10", "10.0", " 10.00 "})
    void shouldAcceptSameTransferWithoutRepeatingWritesOrRequiringLiveToken(String amount) {
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(savedTransfer());
        TradeRecordPO request = transferRequest();
        request.setAmount(amount);
        request.setRemark(""); // SQL 默认空串与未填写备注是同一请求内容。

        assertTrue(service.doTrade(TOKEN, request));

        verifyNoInteractions(userMapper, redissonClient);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"amount", "payee", "channel", "payerAccount", "payeeAccount", "remark"})
    void shouldRejectChangedTransferContentWithoutBalanceWrites(String field) {
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(savedTransfer());
        TradeRecordPO request = transferRequest();
        changeTransferField(request, field);

        assertContentConflict(() -> service.doTrade(TOKEN, request));

        verifyNoInteractions(userMapper, redissonClient);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"user", "type"})
    void shouldStillRejectRequestNumberOwnedByAnotherUserOrBusiness(String field) {
        TradeRecordPO existing = savedTransfer();
        if ("user".equals(field)) existing.setPayUserId(9);
        else existing.setTradeType(TradeTypeEnum.RECHARGE.getCode());
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(existing);

        CommonBizException exception = assertThrows(CommonBizException.class,
                () -> service.doTrade(TOKEN, transferRequest()));

        assertEquals("业务请求号已被使用", exception.getMessage());
        verifyNoInteractions(userMapper, redissonClient);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECHARGE", "WITHDRAW"})
    void shouldAcceptSameExternalTransactionWithoutRepeatingBalanceWrites(String typeName) {
        TradeTypeEnum type = TradeTypeEnum.valueOf(typeName);
        TradeRecordPO existing = savedExternalTransaction(type);
        UserPO expected = user(1, "payer-card");
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(existing);
        when(userMapper.selectOneByIdAndIsDelete(1, 0)).thenReturn(expected);

        UserPO result = callExternalTransaction(type, "10", TradeChannelEnum.WEI_CHAT_PAY);

        assertEquals(expected, result);
        verifyNoInteractions(redissonClient);
        verify(userMapper, never()).increaseBalance(any(), any(BigDecimal.class));
        verify(userMapper, never()).decreaseBalanceIfSufficient(any(), any(BigDecimal.class));
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
    }

    @ParameterizedTest
    @CsvSource({"RECHARGE,amount", "RECHARGE,channel", "WITHDRAW,amount", "WITHDRAW,channel"})
    void shouldRejectChangedExternalTransactionContent(String typeName, String field) {
        TradeTypeEnum type = TradeTypeEnum.valueOf(typeName);
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(savedExternalTransaction(type));
        String amount = "amount".equals(field) ? "11.00" : "10.00";
        TradeChannelEnum channel = "channel".equals(field)
                ? TradeChannelEnum.ALI_PAY : TradeChannelEnum.WEI_CHAT_PAY;

        assertContentConflict(() -> callExternalTransaction(type, amount, channel));

        verifyNoInteractions(userMapper, redissonClient);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
    }

    @Test
    void shouldValidateTransferContentAgainAfterAcquiringLocks() throws Exception {
        stubTokenAndAccountLocks();
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(null, savedTransfer());
        TradeRecordPO request = transferRequest();
        request.setAmount("11.00");

        assertContentConflict(() -> service.doTrade(TOKEN, request));

        verifyNoInteractions(userMapper);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
        verify(tokenBucket, never()).compareAndSet(any(), any());
        verify(payerLock).unlock();
        verify(payeeLock).unlock();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECHARGE", "WITHDRAW"})
    void shouldValidateExternalContentAgainAfterAcquiringLock(String typeName) throws Exception {
        TradeTypeEnum type = TradeTypeEnum.valueOf(typeName);
        when(recordMapper.selectOneByRequestNo("123")).thenReturn(null, savedExternalTransaction(type));
        when(redissonClient.<Long>getBucket("trade:token:1")).thenReturn(tokenBucket);
        when(tokenBucket.get()).thenReturn(TOKEN);
        when(redissonClient.getLock("lock:account:1")).thenReturn(payerLock);
        when(payerLock.tryLock(2L, 10L, TimeUnit.SECONDS)).thenReturn(true);
        when(payerLock.isHeldByCurrentThread()).thenReturn(true);

        assertContentConflict(() -> callExternalTransaction(type, "10.00", TradeChannelEnum.ALI_PAY));

        verifyNoInteractions(userMapper);
        verify(recordMapper, never()).insertSelective(any(TradeRecordPO.class));
        verify(tokenBucket, never()).compareAndSet(any(), any());
        verify(payerLock).unlock();
    }

    private void assertContentConflict(Runnable call) {
        CommonBizException exception = assertThrows(CommonBizException.class, call::run);
        assertEquals("同一业务请求号的交易内容不一致，请获取新的交易请求号", exception.getMessage());
    }

    private UserPO callExternalTransaction(TradeTypeEnum type, String amount, TradeChannelEnum channel) {
        return type == TradeTypeEnum.RECHARGE
                ? service.doRecharge(TOKEN, amount, channel) : service.doWithdraw(TOKEN, amount, channel);
    }

    private TradeRecordPO savedExternalTransaction(TradeTypeEnum type) {
        TradeRecordPO record = new TradeRecordPO();
        record.setRequestNo("123");
        record.setTradeType(type.getCode());
        record.setPayeeUserId(1);
        record.setAmount("10.00");
        record.setTradeChannel(TradeChannelEnum.WEI_CHAT_PAY.getCode());
        return record;
    }

    private TradeRecordPO savedTransfer() {
        TradeRecordPO record = transferRequest();
        record.setRequestNo("123");
        record.setPayUserId(1);
        record.setTradeType(TradeTypeEnum.TRADE.getCode());
        record.setAmount("10.00");
        return record;
    }

    private void changeTransferField(TradeRecordPO request, String field) {
        switch (field) {
            case "amount": request.setAmount("11.00"); break;
            case "payee": request.setPayeeUserId(3); break;
            case "channel": request.setTradeChannel(TradeChannelEnum.ALI_PAY.getCode()); break;
            case "payerAccount": request.setPayAccount("different-payer"); break;
            case "payeeAccount": request.setPayeeAccount("different-payee"); break;
            case "remark": request.setRemark("different remark"); break;
            default: throw new IllegalArgumentException(field);
        }
    }

    private TradeRecordPO transferRequest() {
        TradeRecordPO request = new TradeRecordPO();
        request.setPayeeUserId(2);
        request.setPayAccount("payer-card");
        request.setPayeeAccount("payee-card");
        request.setTradeChannel(TradeChannelEnum.PALM_BANK_PAY.getCode());
        request.setAmount("10");
        return request;
    }

    private UserPO user(int id, String cardId) {
        UserPO user = new UserPO();
        user.setId(id);
        user.setCardId(cardId);
        return user;
    }
}
