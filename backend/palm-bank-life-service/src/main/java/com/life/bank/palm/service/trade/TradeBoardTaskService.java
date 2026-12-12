package com.life.bank.palm.service.trade;

import com.life.bank.palm.dao.trade.mapper.TradeBoardMapper;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.service.trade.utils.TimeUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.commons.lang3.tuple.Triple;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.life.bank.palm.common.utils.CheckUtil;

import javax.annotation.Resource;
import java.util.Date;
import java.util.List;

/**
 * 交易看板聚合任务。所有金额均使用 BigDecimal 计算，不经过浮点数。
 */
@Service
public class TradeBoardTaskService {

    @Resource
    private UserMapper userMapper;

    @Resource
    private TradeRecordMapper tradeRecordMapper;

    @Resource
    private TradeBoardMapper tradeBoardMapper;

    /**
     * 只替换当前用户的派生快照，不改变事实流水。
     * 用户行锁串行化查询刷新与定时刷新；替换失败时同一事务恢复旧快照。
     */
    @Transactional(rollbackFor = Exception.class)
    public TradeBoardSnapshot refreshUserSnapshot(Integer userId) {
        CheckUtil.Biz.INSTANCE.isTrue(userId != null && userId > 0, "用户未登录");
        CheckUtil.Biz.INSTANCE.isTrue(userId.equals(userMapper.lockActiveUserId(userId)), "账户不存在");
        Date refreshedAt = new Date();
        List<TradeRecordPO> records = tradeRecordMapper.selectAllByUserAndConditions(
                userId, null, NumberUtils.INTEGER_ZERO, null, refreshedAt);
        TradeBoardSnapshot snapshot = TradeBoardSnapshot.build(userId, records, refreshedAt);
        tradeBoardMapper.deleteByUserId(userId);
        CheckUtil.Biz.INSTANCE.isTrue(tradeBoardMapper.insertBatch(snapshot.getRows()) == snapshot.getRows().size(),
                "看板快照写入失败");
        return snapshot;
    }

    /**
     * 获取昨日与当前用户有关的完整收支流水，专供对账使用。
     */
    public ReconciliationResult getDailyReconciliationResult(Integer userId) {
        Triple<Date, Date, Integer> range = TimeUtils.getYesterdayBeginAndEnd();
        List<TradeRecordPO> records = tradeRecordMapper.selectAllForReconciliation(
                userId,
                TradeTypeEnum.TRADE.getCode(),
                NumberUtils.INTEGER_ZERO,
                range.getLeft(),
                range.getMiddle());
        return new ReconciliationResult(range, records);
    }

    public static class ReconciliationResult {
        public final Triple<Date, Date, Integer> yesterdayBeginAndEnd;
        public final List<TradeRecordPO> recordPOS;

        public ReconciliationResult(Triple<Date, Date, Integer> yesterdayBeginAndEnd,
                                    List<TradeRecordPO> recordPOS) {
            this.yesterdayBeginAndEnd = yesterdayBeginAndEnd;
            this.recordPOS = recordPOS;
        }
    }
}
