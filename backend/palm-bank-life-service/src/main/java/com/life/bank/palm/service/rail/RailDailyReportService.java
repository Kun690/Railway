package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.rail.RailReportMapper;
import com.life.bank.palm.dao.rail.RailStockMapper;
import com.life.bank.palm.dao.rail.RailRosterMapper;
import com.life.bank.palm.dao.rail.StockItem;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RailDailyReportService {
    private final RailReportMapper reports;
    private final RailStockMapper stock;
    private final RailRosterMapper roster;
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    private final ObjectProvider<Clock> clocks;

    private ZonedDateTime businessTime() {
        return ZonedDateTime.now(clocks.getIfAvailable(() -> Clock.system(BEIJING)).withZone(BEIJING));
    }

    public String authority(int actor, int project, int section) {
        List<Integer> sections = reports.reportingSections(actor,project,section);
        if (!sections.contains(section)) throw new CommonBizException("无当前标段的日报权限");
        List<Integer> stocks = stock.visible(project,actor).stream().filter(s -> sections.contains(s.getSectionId()))
                .map(StockItem::getId).sorted().collect(Collectors.toList());
        List<String> roles=roster.scopes(actor).stream()
                .filter(s -> s.getProjectId()==project && sections.contains(s.getSectionId()))
                .map(s -> s.getSectionId()+"/"+s.getRoles()).collect(Collectors.toList());
        return roles.toString()+"/"+stocks;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> evidence(int actor, int project, int section, String date, String kind, int page) {
        if (page<1 || !Arrays.asList("stock","training","claims","pending").contains(kind)) throw new CommonBizException("核对分类或页码无效");
        LocalDate day=businessTime().toLocalDate().minusDays(1);
        if (!day.toString().equals(date)) throw new CommonBizException("业务日期已切换，请刷新昨日台账");
        authority(actor,project,section);
        List<Map<String,Object>> rows=reports.evidence(actor,project,section,day,kind,(page-1L)*20);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("hasMore",rows.size()>20);
        result.put("rows",rows.subList(0,Math.min(20,rows.size())));
        return result;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> yesterday(int actor, int project, int section) {
        authority(actor,project,section);
        ZonedDateTime now = businessTime();
        LocalDate day = now.toLocalDate().minusDays(1);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("date",day.toString());
        result.put("project",project);
        result.put("sections",reports.reportingSections(actor,project,section));
        result.put("computedAt",now.toOffsetDateTime().toString());
        List<Map<String,Object>> stockRows=reports.stockDay(actor,project,section,day);
        for (Map<String,Object> row : stockRows) {
            row.replaceAll((field,value) -> value instanceof java.math.BigDecimal
                    ? ((java.math.BigDecimal)value).toPlainString() : value);
        }
        result.put("stock",stockRows);
        result.put("training",reports.trainingDay(actor,project,section,day));
        return result;
    }
}
