package com.life.bank.palm.dao.trade.mapper;
import java.util.Date;

import java.util.List;

import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import org.apache.ibatis.annotations.Param;

/**
 * 维护者：lkl
 * @description 针对表【trade_record】的数据库操作Mapper
 * @createDate 2024-04-08 22:46:10
 * @Entity com.life.bank.palm.dao.trade.pojo.TradeRecordPO
 */
public interface TradeRecordMapper {


    int insertSelective(TradeRecordPO tradeRecordPO);

    TradeRecordPO selectOneByRequestNo(@Param("requestNo") String requestNo);


    List<TradeRecordPO> selectAllByPayUserIdAndIsDelete(@Param("payUserId") Integer payUserId,
                                                        @Param("isDelete") Integer isDelete);

    List<TradeRecordPO> selectAllByUserAndConditions(@Param("userId") Integer userId,
                                                     @Param("tradeType") Integer tradeType,
                                                     @Param("isDelete") Integer isDelete,
                                                     @Param("beginTradeTime") Date beginTradeTime,
                                                     @Param("endTradeTime") Date endTradeTime);


    List<TradeRecordPO> selectAllByPayeeUserIdAndTradeChannelAndIsDelete(@Param("payeeUserId") Integer payeeUserId, @Param("tradeChannel") Integer tradeChannel, @Param("isDelete") Integer isDelete);


    List<TradeRecordPO> selectAllByPayUserIdAndTradeChannelAndIsDelete(@Param("payUserId") Integer payUserId, @Param("tradeChannel") Integer tradeChannel, @Param("isDelete") Integer isDelete);


    List<TradeRecordPO> selectAllByPayeeUserIdAndTradeChannelAndIsDeleteAndTradeTimeBetween(@Param("payeeUserId") Integer payeeUserId, @Param("tradeChannel") Integer tradeChannel, @Param("isDelete") Integer isDelete, @Param("beginTradeTime") Date beginTradeTime, @Param("endTradeTime") Date endTradeTime);


    List<TradeRecordPO> selectAllByPayUserIdAndTradeChannelAndIsDeleteAndTradeTimeBetween(@Param("payUserId") Integer payUserId, @Param("tradeChannel") Integer tradeChannel, @Param("isDelete") Integer isDelete, @Param("beginTradeTime") Date beginTradeTime, @Param("endTradeTime") Date endTradeTime);


    /**
     * 查询用户在指定时间范围内需要参与对账的流水。
     *
     * 充值、提现以及转入记录都以当前用户作为收款方保存；转出记录则以当前用户
     * 作为付款方保存。付款方查询只接收普通转账，避免充值渠道使用的虚拟用户 ID
     * 与真实用户 ID 重合时误查到其他用户的流水。
     */
    List<TradeRecordPO> selectAllForReconciliation(@Param("userId") Integer userId,
                                                   @Param("tradeType") Integer tradeType,
                                                   @Param("isDelete") Integer isDelete,
                                                   @Param("beginTradeTime") Date beginTradeTime,
                                                   @Param("endTradeTime") Date endTradeTime);


    List<TradeRecordPO> search(@Param("userId") Integer userId,
                               @Param("keywords") String keywords,
                               @Param("offset") Long offset,
                               @Param("limit") Integer limit);

    int searchCount(@Param("userId") Integer userId,
                    @Param("keywords") String keywords);

    List<TradeRecordPO> selectByRemarkLike(@Param("remark") String remark);

}




