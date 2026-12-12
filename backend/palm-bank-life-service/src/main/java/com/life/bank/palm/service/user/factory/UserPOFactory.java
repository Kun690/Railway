package com.life.bank.palm.service.user.factory;

import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.dao.user.pojo.UserTokenPO;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.user.enums.LoginPlatformEnum;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.time.DateUtils;

import java.security.SecureRandom;
import java.util.Date;

/**
 * 维护者：lkl
 * @description ：TODO
 * @date ：2024/04/05 22:31
 */
public class UserPOFactory {

    public static UserTokenPO initUserToken(Integer userId, String token, LoginPlatformEnum loginPlatform) {
        UserTokenPO tokenPO = new UserTokenPO();
        tokenPO.setToken(token);
        tokenPO.setUserId(userId);
        tokenPO.setPlatform(loginPlatform.getCode());
        tokenPO.setExpireTime(DateUtils.addDays(new Date(), 30));
        return tokenPO;

    }

    public static UserPO initUser(String phone, String encryptPassword) {
        UserPO userPO = new UserPO();
        userPO.setPhone(phone);
        long l = SnowflakeIdUtils.nextId();
        long random19DigitNumber = l % 100000000000000000L;
        userPO.setCardId(String.valueOf(random19DigitNumber));
        userPO.setNickname("银行客户" + RandomStringUtils.randomAlphanumeric(8));
        // 默认头像由前端本地资源提供，不在新用户资料中写入第三方个人地址。
        userPO.setLogo("");
        userPO.setPassword(encryptPassword);
        return userPO;
    }
}
