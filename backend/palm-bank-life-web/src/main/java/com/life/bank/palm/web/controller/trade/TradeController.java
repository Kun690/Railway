package com.life.bank.palm.web.controller.trade;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.common.utils.EnumCache;
import com.life.bank.palm.service.trade.TradeBoardService;
import com.life.bank.palm.service.trade.TradeBoardSnapshot;
import com.life.bank.palm.service.trade.TradeServiceReconciliationService;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.trade.convertor.TradeBoardVOConvertor;
import com.life.bank.palm.web.controller.trade.convertor.TradeVOConvertor;
import com.life.bank.palm.web.controller.trade.vo.*;
import com.life.bank.palm.web.controller.user.convertor.UserVOConvertor;
import com.life.bank.palm.dao.trade.pojo.TradeBoardPO;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.web.controller.user.vo.UserVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.List;

/**
 * 维护者：lkl
 * @description ：转账部分核心接口
 * @date ：2024/04/14 00:09
 */
@RestController
@RequestMapping("trade")
@Api(tags = "转账部分核心接口")
public class TradeController {

    @Autowired
    private TradeServiceReconciliationService tradeServiceReconciliationService;

    @Autowired
    private TradeBoardService tradeBoardService;


    @GetMapping("search/trade-user")
    @ApiOperation("根据卡号或者用户名称搜索转账用户")
    @LoginRequired
    public CommonResponse<List<UserVO>> searchUserForTrade(@RequestParam(value = "keywords") @ApiParam("搜索关键字") String keywords) {
        List<UserPO> userPOS = tradeServiceReconciliationService.searchUserForTrade(keywords);
        List<UserVO> vos = UserVOConvertor.INSTANCE.toVOS(userPOS);
        vos.forEach(user -> {
            user.setPhone(null);
            user.setEmail(null);
            user.setBalance(null);
        });
        return CommonResponse.buildSuccess(vos);
    }


    @GetMapping("query/support-trade-channel")
    @ApiOperation("获取支持的交易转账渠道")
    public CommonResponse<List<TradeSupportChannelVO>> getSupportTradeChannel() {
        List<TradeChannelEnum> allTradeEnum = tradeServiceReconciliationService.getAllTradeEnum();
        List<TradeSupportChannelVO> vos = TradeVOConvertor.INSTANCE.toVOS(allTradeEnum);
        return CommonResponse.buildSuccess(vos);
    }


    @GetMapping("query/trading-token")
    @ApiOperation("获取交易token，服务端下发，每次真实交易前前端获取，调用交易接口的时候前端传入，后端进行校验")
    @LoginRequired
    public CommonResponse<String> getTradingToken() {
        Long tradeCode = tradeServiceReconciliationService.getTradeCode();
        return CommonResponse.buildSuccess(String.valueOf(tradeCode));
    }

    @PostMapping("do-trading")
    @ApiOperation("执行交易")
    @LoginRequired
    public CommonResponse<Boolean> doTrading(@RequestBody @ApiParam("转账入参实体") TradingReqVO reqVO) {
        CheckUtil.Biz.INSTANCE
                .noNull(reqVO, "入参不合法")
                .strNotBlank(reqVO.getUniqueToken(), "交易已过期")
                .isTrue(NumberUtils.isDigits(reqVO.getUniqueToken()), "入参不合法")
                .strNotBlank(reqVO.getAmount(), "入参金额不合法");

        TradeRecordPO tradeRecordPO = TradeVOConvertor.INSTANCE.voPO(reqVO);
        Boolean result = tradeServiceReconciliationService.doTrade(Long.valueOf(reqVO.getUniqueToken()), tradeRecordPO);
        return CommonResponse.buildSuccess(result);
    }

    @GetMapping("my-trades")
    @ApiOperation("查询我的所有交易记录")
    @LoginRequired
    public CommonResponse<List<TradeRecordVO>> getMyTradeRecords(@RequestParam(value = "tradeType", required = false)
                                                                     @ApiParam("RECHARGE(充值),TRADE(转账),WITHDRAW(提现)") String tradeType,
                                                                 @RequestParam(name = "startTime", required = false)
                                                                     @DateTimeFormat(pattern="yyyy-MM-dd HH:mm:ss")
                                                                     @ApiParam("开始时间") Date startTime,
                                                                 @RequestParam(name = "endTime", required = false)
                                                                    @DateTimeFormat(pattern="yyyy-MM-dd HH:mm:ss")
                                                                    @ApiParam("结束时间")Date endTime) {

        CheckUtil.Biz.INSTANCE.isTrue(startTime == null || endTime == null || !startTime.after(endTime),
                "开始时间不能晚于结束时间");
        TradeTypeEnum tradeTypeEnum = StringUtils.isBlank(tradeType)
                ? null
                : EnumCache.findByName(TradeTypeEnum.class, tradeType, null);
        CheckUtil.Biz.INSTANCE.isTrue(StringUtils.isBlank(tradeType) || tradeTypeEnum != null, "交易类型不支持");
        List<TradeRecordPO> myTradeRecords = tradeServiceReconciliationService.getMyTradeRecords(
                tradeTypeEnum == null ? null : tradeTypeEnum.getCode(), startTime, endTime);
        List<TradeRecordVO> records = TradeVOConvertor.INSTANCE.toRecords(myTradeRecords);
        return CommonResponse.buildSuccess(records);
    }


    @GetMapping("trade-data")
    @ApiOperation("查询营收支出数据")
    @LoginRequired
    public CommonResponse<TradeBoardAllVo> getTradeDataBoard(@RequestParam(value = "userTradeType") @ApiParam("类型") Integer userTradeType) {
        CheckUtil.Biz.INSTANCE.isTrue(Integer.valueOf(1).equals(userTradeType) || Integer.valueOf(2).equals(userTradeType),
                "收支类型不合法");
        TradeBoardSnapshot snapshot = tradeBoardService.getCurrentSnapshot();
        TradeBoardAllVo tradeBoardAllVo = new TradeBoardAllVo();
        List<TradeBoardPO> dateList = snapshot.getSeries(userTradeType, 1);
        List<TradeBoardPO> monthList = snapshot.getSeries(userTradeType, 2);
        tradeBoardAllVo.setDateList(TradeBoardVOConvertor.INSTANCE.toRecords(dateList));
        tradeBoardAllVo.setMonthList(TradeBoardVOConvertor.INSTANCE.toRecords(monthList));
        tradeBoardAllVo.setRefreshedAt(snapshot.getRefreshedAt());
        return CommonResponse.buildSuccess(tradeBoardAllVo);
    }


    @GetMapping("trade-checking-data")
    @ApiOperation("查询对对账数据")
    @LoginRequired
    public CommonResponse<TradeBoardCheckingVo> getTradeDataBoard() {
        TradeBoardSnapshot snapshot = tradeBoardService.getCurrentSnapshot();
        TradeBoardCheckingVo tradeBoardCheckingVo = new TradeBoardCheckingVo();
        List<TradeBoardPO> revenueList = snapshot.getChannelTotals(1);
        List<TradeBoardPO> payList = snapshot.getChannelTotals(2);
        tradeBoardCheckingVo.setRevenueList(TradeBoardVOConvertor.INSTANCE.toRecords(revenueList));
        tradeBoardCheckingVo.setPayList(TradeBoardVOConvertor.INSTANCE.toRecords(payList));
        tradeBoardCheckingVo.setRefreshedAt(snapshot.getRefreshedAt());
        tradeBoardCheckingVo.setTotalIncome(snapshot.getTotal(1));
        tradeBoardCheckingVo.setTotalExpense(snapshot.getTotal(2));
        return CommonResponse.buildSuccess(tradeBoardCheckingVo);
    }

}
