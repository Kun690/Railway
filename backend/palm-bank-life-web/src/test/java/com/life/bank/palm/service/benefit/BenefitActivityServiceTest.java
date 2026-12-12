package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.bo.BenefitActivityBO;
import com.life.bank.palm.service.benefit.cache.BenefitActivityCacheClient;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import com.life.bank.palm.service.benefit.enums.BenefitActivityStatusEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitActivityServiceTest {

    @Mock
    private AiBenefitActivityMapper activityMapper;
    @Mock
    private BenefitActivityCacheClient cacheClient;

    @Test
    void shouldReturnActivityWithDisplayStockAndTimeStatus() {
        BenefitActivityService service = service();
        AiBenefitActivityPO activity = activity(1L);
        activity.setBeginTime(new Date(System.currentTimeMillis() - 1000L));
        when(cacheClient.getActivity(eq(1L), any())).thenReturn(activity);
        when(cacheClient.getDisplayStock(activity)).thenReturn(75);

        BenefitActivityBO result = service.getActivityDetail(1L);

        assertEquals(75, result.getDisplayStock());
        assertEquals(BenefitActivityStatusEnum.IN_PROGRESS, result.getActivityStatus());
    }

    @Test
    void shouldReturnUnifiedBusinessErrorForMissingActivity() {
        BenefitActivityService service = service();
        when(cacheClient.getActivity(eq(2L), any())).thenReturn(null);

        CommonBizException exception = assertThrows(
                CommonBizException.class, () -> service.getActivityDetail(2L));

        assertEquals("活动不存在", exception.getErrorMsg());
    }

    @Test
    void shouldRejectInvalidActivityIdBeforeCacheAccess() {
        BenefitActivityService service = service();

        assertThrows(CommonBizException.class, () -> service.getActivityDetail(0L));

        verify(cacheClient, never()).getActivity(any(), any());
    }

    @Test
    void shouldEvictCacheOnlyAfterDatabaseTransactionCommits() {
        BenefitActivityService service = service();
        AiBenefitActivityPO activity = activity(3L);
        when(activityMapper.updateByIdAndVersion(activity)).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.updateActivity(activity);
            verify(cacheClient, never()).evictActivity(3L);

            List<TransactionSynchronization> synchronizations = new ArrayList<>(
                    TransactionSynchronizationManager.getSynchronizations());
            synchronizations.forEach(TransactionSynchronization::afterCommit);
            verify(cacheClient).evictActivity(3L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void shouldContinueWarmupWhenOneActivityFails() {
        BenefitActivityService service = service();
        AiBenefitActivityPO first = activity(4L);
        AiBenefitActivityPO second = activity(5L);
        when(activityMapper.selectWarmupCandidates(eq(1), any(Date.class), any(Date.class)))
                .thenReturn(Arrays.asList(first, second));
        doThrow(new CommonBizException("redis down")).when(cacheClient).preheatActivity(first);

        service.warmupUpcomingActivities();

        verify(cacheClient).preheatActivity(first);
        verify(cacheClient).preheatActivity(second);
    }

    private BenefitActivityService service() {
        BenefitCacheProperties properties = new BenefitCacheProperties();
        properties.setWarmupLookAheadMinutes(30);
        return new BenefitActivityService(activityMapper, cacheClient, properties);
    }

    private AiBenefitActivityPO activity(Long id) {
        AiBenefitActivityPO activity = new AiBenefitActivityPO();
        activity.setId(id);
        activity.setActivityName("AI benefit");
        activity.setStatus(1);
        activity.setTotalStock(100);
        activity.setAvailableStock(100);
        activity.setQuotaAmount(10);
        activity.setBeginTime(new Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)));
        activity.setEndTime(new Date(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(2)));
        activity.setVersion(0);
        return activity;
    }
}
