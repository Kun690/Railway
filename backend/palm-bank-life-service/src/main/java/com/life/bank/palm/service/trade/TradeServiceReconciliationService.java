package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.annotations.LogAspectAnnotation;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.service.trade.factory.TradeRecordFactory;
import com.life.bank.palm.service.trade.utils.MoneyUtils;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 账户资金变更服务。Redis 锁只用于降低并发冲突，最终正确性由数据库
 * 条件更新、事务和 trade_record.request_no 唯一约束保证。
 */
@Service
public class TradeServiceReconciliationService {


    private static final String TRADE_UNIQUE_CODE_KEY = "trade:token:%d";
    private static final String ACCOUNT_LOCK_KEY = "lock:account:%d";


    @Autowired
    private UserMapper userMapper;
    @Autowired
    private TradeRecordMapper recordMapper;
    @Autowired
    private RedissonClient redissonClient;

    public List<UserPO> searchUserForTrade(String keywords) {
        if (StringUtils.isBlank(keywords)) {
            return userMapper.selectAllByIsDelete(NumberUtils.INTEGER_ZERO);
        }
        return userMapper.selectAllByNicknameLikeOrCardIdLike(keywords, NumberUtils.INTEGER_ZERO);
    }

    public List<TradeChannelEnum> getAllTradeEnum() {
        return Arrays.stream(TradeChannelEnum.values()).collect(Collectors.toList());
    }

    public Long getTradeCode() {
        Integer userId = requireCurrentUserId();
        return TradeCoordination.issue(redissonClient, String.format(TRADE_UNIQUE_CODE_KEY, userId));
    }

    @Transactional(rollbackFor = Exception.class)
    public UserPO doRecharge(Long token, String amount, TradeChannelEnum tradeChannel) {
        Integer userId = requireCurrentUserId();
        BigDecimal tradeAmount = MoneyUtils.parsePositiveAmount(amount);
        validateExternalChannel(tradeChannel);

        TradeRecordPO existing = findIdempotentRecord(
                token, userId, TradeTypeEnum.RECHARGE, tradeAmount, tradeChannel.getCode());
        if (existing != null) {
            return loadUser(userId);
        }
        validateTradeToken(userId, token);

        return withAccountLocks(Collections.singletonList(userId), () -> {
            TradeRecordPO lockedExisting = findIdempotentRecord(
                    token, userId, TradeTypeEnum.RECHARGE, tradeAmount, tradeChannel.getCode());
            if (lockedExisting != null) {
                return loadUser(userId);
            }
            CheckUtil.Biz.INSTANCE.isTrue(userMapper.increaseBalance(userId, tradeAmount) == 1,
                    "充值账户不存在");
            UserPO user = loadUser(userId);
            TradeRecordPO record = TradeRecordFactory.buildRecordForRecharge(
                    user, tradeAmount, tradeChannel, TradeTypeEnum.RECHARGE);
            record.setRequestNo(String.valueOf(token));
            CheckUtil.Biz.INSTANCE.isTrue(recordMapper.insertSelective(record) == 1, "充值流水写入失败");
            deleteTradeTokenAfterCommit(userId, token);
            return user;
        });
    }

    @Transactional(rollbackFor = Exception.class)
    public UserPO doWithdraw(Long token, String amount, TradeChannelEnum tradeChannel) {
        Integer userId = requireCurrentUserId();
        BigDecimal withdrawAmount = MoneyUtils.parsePositiveAmount(amount);
        validateExternalChannel(tradeChannel);

        TradeRecordPO existing = findIdempotentRecord(
                token, userId, TradeTypeEnum.WITHDRAW, withdrawAmount, tradeChannel.getCode());
        if (existing != null) {
            return loadUser(userId);
        }
        validateTradeToken(userId, token);

        return withAccountLocks(Collections.singletonList(userId), () -> {
            TradeRecordPO lockedExisting = findIdempotentRecord(
                    token, userId, TradeTypeEnum.WITHDRAW, withdrawAmount, tradeChannel.getCode());
            if (lockedExisting != null) {
                return loadUser(userId);
            }
            CheckUtil.Biz.INSTANCE.isTrue(
                    userMapper.decreaseBalanceIfSufficient(userId, withdrawAmount) == 1,
                    "余额不足");
            UserPO user = loadUser(userId);
            TradeRecordPO record = TradeRecordFactory.buildRecordForRecharge(
                    user, withdrawAmount, tradeChannel, TradeTypeEnum.WITHDRAW);
            record.setRequestNo(String.valueOf(token));
            CheckUtil.Biz.INSTANCE.isTrue(recordMapper.insertSelective(record) == 1, "提现流水写入失败");
            deleteTradeTokenAfterCommit(userId, token);
            return user;
        });
    }

    @Transactional(rollbackFor = Exception.class)
    @LogAspectAnnotation(paramsEnabled = false, resultEnabled = false)
    public Boolean doTrade(Long token, TradeRecordPO requestRecord) {
        Integer payerId = requireCurrentUserId();
        CheckUtil.Biz.INSTANCE
                .noNull(requestRecord, "交易入参不合法")
                .noNull(requestRecord.getPayeeUserId(), "收款用户不能为空");
        BigDecimal tradeAmount = MoneyUtils.parsePositiveAmount(requestRecord.getAmount());

        TradeRecordPO existing = findIdempotentTransferRecord(token, payerId, requestRecord, tradeAmount);
        if (existing != null) {
            return Boolean.TRUE;
        }
        validateTradeToken(payerId, token);

        Integer payeeId = requestRecord.getPayeeUserId();
        CheckUtil.Biz.INSTANCE.isTrue(!payerId.equals(payeeId), "不能自己给自己转账");
        return withAccountLocks(Arrays.asList(payerId, payeeId), () -> {
            TradeRecordPO lockedExisting = findIdempotentTransferRecord(token, payerId, requestRecord, tradeAmount);
            if (lockedExisting != null) {
                return Boolean.TRUE;
            }

            UserPO payer = loadUser(payerId);
            UserPO payee = loadUser(payeeId);
            CheckUtil.Biz.INSTANCE
                    .isTrue(StringUtils.equals(requestRecord.getPayAccount(), payer.getCardId()), "付款卡号不合法")
                    .isTrue(StringUtils.equals(requestRecord.getPayeeAccount(), payee.getCardId()), "收款卡号不合法")
                    .isTrue(TradeChannelEnum.PALM_BANK_PAY.getCode().equals(requestRecord.getTradeChannel()),
                            "转账渠道不支持");

            CheckUtil.Biz.INSTANCE.isTrue(
                    userMapper.decreaseBalanceIfSufficient(payerId, tradeAmount) == 1,
                    "当前账户余额不足");
            CheckUtil.Biz.INSTANCE.isTrue(userMapper.increaseBalance(payeeId, tradeAmount) == 1,
                    "收款账户不存在");

            requestRecord.setRequestNo(String.valueOf(token));
            requestRecord.setPayUserId(payerId);
            requestRecord.setTradeType(TradeTypeEnum.TRADE.getCode());
            requestRecord.setTradeChannel(TradeChannelEnum.PALM_BANK_PAY.getCode());
            requestRecord.setAmount(tradeAmount.toPlainString());
            CheckUtil.Biz.INSTANCE.isTrue(recordMapper.insertSelective(requestRecord) == 1, "转账流水写入失败");
            deleteTradeTokenAfterCommit(payerId, token);
            return Boolean.TRUE;
        });
    }

    public List<TradeRecordPO> getMyTradeRecords(Integer tradeType, Date startTime, Date endTime) {
        return recordMapper.selectAllByUserAndConditions(
                requireCurrentUserId(), tradeType, NumberUtils.INTEGER_ZERO, startTime, endTime);
    }

    private Integer requireCurrentUserId() {
        Integer userId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.noNull(userId, "用户未登录");
        return userId;
    }

    private UserPO loadUser(Integer userId) {
        UserPO user = userMapper.selectOneByIdAndIsDelete(userId, NumberUtils.INTEGER_ZERO);
        CheckUtil.Biz.INSTANCE.noNull(user, "账户不存在");
        return user;
    }

    private void validateExternalChannel(TradeChannelEnum tradeChannel) {
        CheckUtil.Biz.INSTANCE
                .noNull(tradeChannel, "交易渠道不支持")
                .isTrue(tradeChannel == TradeChannelEnum.ALI_PAY || tradeChannel == TradeChannelEnum.WEI_CHAT_PAY,
                        "交易渠道不支持");
    }

    private void validateTradeToken(Integer userId, Long token) {
        CheckUtil.Biz.INSTANCE.noNull(token, "交易请求已过期");
        RBucket<Long> codeCache = redissonClient.getBucket(String.format(TRADE_UNIQUE_CODE_KEY, userId));
        CheckUtil.Biz.INSTANCE.isTrue(token.equals(codeCache.get()), "交易请求已过期");
    }

    private TradeRecordPO findIdempotentRecord(Long token, Integer userId, TradeTypeEnum type,
                                              BigDecimal amount, Integer tradeChannel) {
        if (token == null) {
            return null;
        }
        TradeRecordPO record = recordMapper.selectOneByRequestNo(String.valueOf(token));
        if (record == null) {
            return null;
        }
        boolean ownedByUser = type == TradeTypeEnum.TRADE
                ? userId.equals(record.getPayUserId())
                : userId.equals(record.getPayeeUserId());
        CheckUtil.Biz.INSTANCE.isTrue(ownedByUser && Integer.valueOf(type.getCode()).equals(record.getTradeType()),
                "业务请求号已被使用");
        checkIdempotentContent(sameAmount(amount, record.getAmount())
                && Objects.equals(tradeChannel, record.getTradeChannel()));
        return record;
    }

    private TradeRecordPO findIdempotentTransferRecord(Long token, Integer payerId,
                                                       TradeRecordPO request, BigDecimal amount) {
        TradeRecordPO record = findIdempotentRecord(
                token, payerId, TradeTypeEnum.TRADE, amount, request.getTradeChannel());
        if (record != null) {
            checkIdempotentContent(Objects.equals(request.getPayeeUserId(), record.getPayeeUserId())
                    && StringUtils.equals(request.getPayAccount(), record.getPayAccount())
                    && StringUtils.equals(request.getPayeeAccount(), record.getPayeeAccount())
                    && StringUtils.equals(StringUtils.defaultString(request.getRemark()),
                            StringUtils.defaultString(record.getRemark())));
        }
        return record;
    }

    private boolean sameAmount(BigDecimal amount, String recordedAmount) {
        if (recordedAmount == null) {
            return false;
        }
        try {
            // 比较金额值，不将 10、10.0 和 10.00 误判为不同交易。
            return amount.compareTo(new BigDecimal(recordedAmount)) == 0;
        } catch (NumberFormatException invalidRecordedAmount) {
            return false;
        }
    }

    private void checkIdempotentContent(boolean sameContent) {
        CheckUtil.Biz.INSTANCE.isTrue(sameContent,
                "同一业务请求号的交易内容不一致，请获取新的交易请求号");
    }

    private void deleteTradeTokenAfterCommit(Integer userId, Long token) {
        TradeCoordination.consumeAfterCommit(redissonClient, String.format(TRADE_UNIQUE_CODE_KEY, userId), token);
    }

    private <T> T withAccountLocks(List<Integer> accountIds, Supplier<T> action) {
        return TradeCoordination.withLocks(redissonClient, ACCOUNT_LOCK_KEY, "账户", accountIds, action);
    }
}
