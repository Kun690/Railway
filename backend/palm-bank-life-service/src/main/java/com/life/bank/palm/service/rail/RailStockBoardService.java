package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.rail.RailStockMapper;
import com.life.bank.palm.dao.rail.StockItem;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class RailStockBoardService {
    private final RailStockMapper mapper;

    public RailStockBoardService(RailStockMapper mapper) { this.mapper = mapper; }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void refresh(int project) {
        mapper.lockProject(project);
        mapper.clearDays(project);
        mapper.rebuildDays(project);
        mapper.markRefresh(project);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StockReport report(int project, int spec, Integer stock) {
        List<StockItem> items = mapper.visible(project, RequestContextUtil.getCurrentUserId()).stream()
                .filter(i -> i.getSpecId() == spec).collect(Collectors.toList());
        if (items.isEmpty() || (stock == null && items.size() != mapper.stockCount(project, spec))
                || (stock != null && items.stream().noneMatch(i -> stock.equals(i.getId()))))
            throw new CommonBizException("无此统计范围权限");
        String time = mapper.refreshedAt(project);
        if (time == null) throw new CommonBizException("尚未生成快照，请刷新看板");
        return new StockReport(time, items.get(0).getUnit(), mapper.days(project, spec, stock),
                LocalDate.parse(time.substring(0,10)), stock == null);
    }
}
