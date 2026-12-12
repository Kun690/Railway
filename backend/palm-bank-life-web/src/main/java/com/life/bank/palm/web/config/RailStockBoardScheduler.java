package com.life.bank.palm.web.config;

import com.life.bank.palm.dao.rail.RailStockMapper;
import com.life.bank.palm.service.rail.RailStockBoardService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("railway")
public class RailStockBoardScheduler {
    private final RailStockMapper mapper;
    private final RailStockBoardService board;

    public RailStockBoardScheduler(RailStockMapper mapper, RailStockBoardService board) {
        this.mapper = mapper;
        this.board = board;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(initialDelayString = "${trade.board.refresh-delay-ms:300000}", fixedDelayString = "${trade.board.refresh-delay-ms:300000}")
    public void refresh() {
        for (int project : mapper.projects()) {
            try { board.refresh(project); }
            catch (RuntimeException e) { log.error("铁路看板刷新失败 projectId={}", project, e); }
        }
    }
}
