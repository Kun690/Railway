package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;


/**
 * 维护者：lkl
 */
@Service
public class TradeBoardService {
    @Autowired
    private TradeBoardTaskService tradeBoardTaskService;

    public TradeBoardSnapshot getCurrentSnapshot() {
        Integer userId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.noNull(userId, "用户未登录");
        return tradeBoardTaskService.refreshUserSnapshot(userId);
    }
}
