package com.life.bank.palm.web.config;

import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
public class TradeBoardRefreshScheduler {
    private final UserMapper userMapper;
    private final TradeBoardTaskService taskService;
    private final AtomicBoolean running = new AtomicBoolean();

    @Value("${trade.board.refresh-enabled:true}")
    private boolean enabled;

    public TradeBoardRefreshScheduler(UserMapper userMapper, TradeBoardTaskService taskService) {
        this.userMapper = userMapper;
        this.taskService = taskService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() { refresh(); }

    @Scheduled(initialDelayString = "${trade.board.refresh-delay-ms:300000}",
            fixedDelayString = "${trade.board.refresh-delay-ms:300000}")
    public void refresh() {
        if (!enabled || !running.compareAndSet(false, true)) return;
        try {
            int success = 0;
            for (UserPO user : userMapper.selectAllByIsDelete(0)) {
                try {
                    taskService.refreshUserSnapshot(user.getId());
                    success++;
                } catch (RuntimeException exception) {
                    log.error("用户看板汇总失败，userId={}", user.getId(), exception);
                }
            }
            log.info("交易看板汇总完成，successCount={}", success);
        } catch (RuntimeException exception) {
            log.error("交易看板汇总任务失败", exception);
        } finally {
            running.set(false);
        }
    }
}
