package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.trade.mapper.TradeBoardMapper;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TradeBoardTaskServiceTest {
    @Test
    void shouldReplaceOnlyOwnedSnapshotAndReturnZeroSeriesForNewUser() {
        UserMapper users = mock(UserMapper.class);
        TradeRecordMapper records = mock(TradeRecordMapper.class);
        TradeBoardMapper boards = mock(TradeBoardMapper.class);
        TradeBoardTaskService service = service(users, records, boards);
        when(users.lockActiveUserId(7)).thenReturn(7);
        when(records.selectAllByUserAndConditions(eq(7), isNull(), eq(0), isNull(), any()))
                .thenReturn(Collections.emptyList());
        when(boards.insertBatch(anyList())).thenAnswer(invocation -> ((java.util.List<?>) invocation.getArgument(0)).size());
        TradeBoardSnapshot result = service.refreshUserSnapshot(7);
        verify(boards).deleteByUserId(7);
        assertEquals(7, result.getSeries(1, 1).size());
        assertEquals("0.00", result.getSeries(1, 1).get(0).getAmount());
        assertEquals(90, result.getRows().size());
    }

    @Test
    void shouldRejectMissingUserBeforeReadingOrReplacingSnapshot() {
        UserMapper users = mock(UserMapper.class);
        TradeRecordMapper records = mock(TradeRecordMapper.class);
        TradeBoardMapper boards = mock(TradeBoardMapper.class);
        assertThrows(CommonBizException.class, () -> service(users, records, boards).refreshUserSnapshot(7));
        verifyNoInteractions(records, boards);
    }

    @Test
    void shouldKeepCompleteDailyReconciliationQuerySeparateFromSnapshotRefresh() {
        UserMapper users = mock(UserMapper.class);
        TradeRecordMapper records = mock(TradeRecordMapper.class);
        TradeBoardMapper boards = mock(TradeBoardMapper.class);
        List<TradeRecordPO> facts = Collections.singletonList(new TradeRecordPO());
        when(records.selectAllForReconciliation(eq(7), eq(TradeTypeEnum.TRADE.getCode()), eq(0),
                any(Date.class), any(Date.class))).thenReturn(facts);

        TradeBoardTaskService.ReconciliationResult result = service(users, records, boards)
                .getDailyReconciliationResult(7);

        assertSame(facts, result.recordPOS);
        assertTrue(result.yesterdayBeginAndEnd.getLeft().before(result.yesterdayBeginAndEnd.getMiddle()));
        verify(records).selectAllForReconciliation(7, TradeTypeEnum.TRADE.getCode(), 0,
                result.yesterdayBeginAndEnd.getLeft(), result.yesterdayBeginAndEnd.getMiddle());
        verify(records, never()).selectAllByUserAndConditions(anyInt(), any(), anyInt(), any(), any());
        verifyNoInteractions(users, boards);
    }

    private TradeBoardTaskService service(UserMapper users, TradeRecordMapper records, TradeBoardMapper boards) {
        TradeBoardTaskService service = new TradeBoardTaskService();
        ReflectionTestUtils.setField(service, "userMapper", users);
        ReflectionTestUtils.setField(service, "tradeRecordMapper", records);
        ReflectionTestUtils.setField(service, "tradeBoardMapper", boards);
        return service;
    }
}
