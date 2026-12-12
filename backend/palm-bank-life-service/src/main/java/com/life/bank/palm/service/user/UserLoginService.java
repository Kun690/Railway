package com.life.bank.palm.service.user;

import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.service.user.enums.LoginPlatformEnum;
import com.life.bank.palm.service.user.factory.UserPOFactory;
import com.life.bank.palm.service.user.utils.LegacyAesPasswordDecoder;
import com.life.bank.palm.service.user.utils.PhoneCheckUtil;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.mapper.UserTokenMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.dao.user.pojo.UserTokenPO;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;

/**
 * 维护者：lkl
 * @description ：UserLoginService
 * @date ：2024/04/04 21:37
 */
@Service
public class UserLoginService {

    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserTokenMapper userTokenMapper;
    private static final PasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Value("${security.password.legacy-aes-key:}")
    private String legacyPasswordAesKey;

    /**
     * 登录接口
     */
    @Transactional(rollbackFor = Exception.class)
    public String login(String phone, String password) {
        CheckUtil.Biz.INSTANCE
                .isTrue(PhoneCheckUtil.checkPhoneValidate(phone), "输入手机号不合法")
                .strNotBlank(password, "密码不能为空");
        UserPO userPO = userMapper.selectOneByPhoneAndIsDelete(phone, NumberUtils.INTEGER_ZERO);
        CheckUtil.Biz.INSTANCE
                .noNull(userPO, "手机号不存在")
                .isTrue(matchesPassword(password, userPO.getPassword()), "密码错误");

        // 保留旧密码登录兼容；超长 AES 密码不迁移为会截断的 BCrypt，待用户主动修改。
        if (!isBcryptHash(userPO.getPassword()) && isWithinBcryptLimit(password)) {
            String bcryptPassword = PASSWORD_ENCODER.encode(password);
            CheckUtil.Biz.INSTANCE.isTrue(userMapper.updatePasswordById(userPO.getId(), bcryptPassword) == 1,
                    "密码安全升级失败，请重试");
            userPO.setPassword(bcryptPassword);
        }
        return this.restoreLoginToken(userPO);
    }

    /**
     * 注册接口
     */
    @Transactional(rollbackFor = Exception.class)
    public String register(String phone, String password) {
        // 验证输入合法性
        validatePhoneAndPassword(phone, password);

        // 根据手机号查询用户，是否存在
        UserPO userPO = userMapper.selectOneByPhoneAndIsDelete(phone, NumberUtils.INTEGER_ZERO);
        CheckUtil.Biz.INSTANCE
                .isTrue(userPO == null, "当前手机号已注册，去登录");

        UserPO initUser = UserPOFactory.initUser(phone, PASSWORD_ENCODER.encode(password));
        CheckUtil.Biz.INSTANCE.isTrue(userMapper.insertSelective(initUser) == 1, "注册失败，请重试");
        CheckUtil.Biz.INSTANCE.noNull(initUser.getId(), "注册失败，请重试");
        return this.restoreLoginToken(initUser);
    }

    /**
     * 更新数据库token表私有方法
     */
    private String restoreLoginToken(UserPO userPO) {
        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        userTokenMapper.updateIsDeleteByUserIdAndPlatform(NumberUtils.INTEGER_ONE, userPO.getId(), LoginPlatformEnum.PC.getCode());
        UserTokenPO tokenPO = UserPOFactory.initUserToken(userPO.getId(), token, LoginPlatformEnum.PC);
        userTokenMapper.insertSelective(tokenPO);
        RequestContextUtil.initUser(userPO);
        return token;
    }

    /**
     * 登出接口：删除token。web层清除cookie
     */
    public void logout(String token) {
        if (StringUtils.isNotBlank(token)) {
            userTokenMapper.updateIsDeleteByToken(NumberUtils.INTEGER_ONE, token);
        }
    }

    /**
     * 更新用户信息
     */
    @Transactional(rollbackFor = Exception.class)
    public UserPO updateAccount(UserPO updateUser) {
        Integer userId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE
                .noNull(userId, "请先登录")
                .noNull(updateUser, "入参不合法");

        String nickname = StringUtils.trimToEmpty(updateUser.getNickname());
        String schoolName = StringUtils.trimToEmpty(updateUser.getSchoolName());
        String email = StringUtils.trimToEmpty(updateUser.getEmail());
        Integer gender = updateUser.getGender();
        CheckUtil.Biz.INSTANCE
                .strNotBlank(nickname, "昵称不能为空")
                .isTrue(nickname.length() <= 64, "昵称不能超过64个字符")
                .isTrue(schoolName.length() <= 128, "学校名称不能超过128个字符")
                .isTrue(email.length() <= 128, "邮箱不能超过128个字符")
                .isTrue(gender == null || gender == 0 || gender == 1, "性别参数不合法");

        UserPO profile = new UserPO();
        profile.setId(userId);
        profile.setNickname(nickname);
        profile.setSchoolName(schoolName);
        profile.setEmail(email);
        profile.setGender(gender);
        CheckUtil.Biz.INSTANCE.isTrue(userMapper.updateProfileById(profile) == 1, "用户不存在或资料更新失败");
        return userMapper.selectOneByIdAndIsDelete(userId, NumberUtils.INTEGER_ZERO);
    }


    /**
     * 根据token查询用户信息：主要是给拦截器用
     */
    public UserPO parseUserByToken(String token) {
        UserTokenPO userTokenPO = userTokenMapper.selectOneByTokenAndPlatformAndIsDelete(token, LoginPlatformEnum.PC.getCode(), NumberUtils.INTEGER_ZERO);
        // token 已经过期
        if (userTokenPO == null || userTokenPO.getExpireTime().before(new Date())) {
            return null;
        }
        return userMapper.selectOneByIdAndIsDelete(userTokenPO.getUserId(), NumberUtils.INTEGER_ZERO);
    }

    @Transactional(rollbackFor = Exception.class)
    public String changePassword(String currentPassword, String newPassword) {
        CheckUtil.Biz.INSTANCE
                .noNull(RequestContextUtil.getCurrentUserId(), "请先登录")
                .strNotBlank(currentPassword, "当前密码不能为空")
                .strNotBlank(newPassword, "新密码不能为空");
        validateNewPassword(newPassword);

        UserPO userPO = userMapper.selectOneByIdAndIsDelete(RequestContextUtil.getCurrentUserId(), NumberUtils.INTEGER_ZERO);
        CheckUtil.Biz.INSTANCE
                .noNull(userPO, "用户不存在")
                .isTrue(matchesPassword(currentPassword, userPO.getPassword()), "当前密码错误")
                .isTrue(!matchesPassword(newPassword, userPO.getPassword()), "新密码不能与原密码一致");
        String bcryptPassword = PASSWORD_ENCODER.encode(newPassword);
        CheckUtil.Biz.INSTANCE.isTrue(userMapper.updatePasswordById(userPO.getId(), bcryptPassword) == 1,
                "密码修改失败");
        userPO.setPassword(bcryptPassword);

        // 更新token
        return this.restoreLoginToken(userPO);
    }




    private void validatePhoneAndPassword(String phone, String password) {
        CheckUtil.Biz.INSTANCE
                .isTrue(PhoneCheckUtil.checkPhoneValidate(phone), "输入手机号不合法");
        validateNewPassword(password);
    }

    private void validateNewPassword(String password) {
        CheckUtil.Biz.INSTANCE
                .strNotBlank(password, "密码不能为空")
                .isTrue(password.length() >= 8, "密码不能低于8位数")
                .isTrue(isWithinBcryptLimit(password), "密码的 UTF-8 编码不能超过72字节");
    }

    private boolean isWithinBcryptLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private boolean matchesPassword(String rawPassword, String encodedPassword) {
        if (StringUtils.isBlank(rawPassword) || StringUtils.isBlank(encodedPassword)) {
            return false;
        }
        if (isBcryptHash(encodedPassword)) {
            return PASSWORD_ENCODER.matches(rawPassword, encodedPassword);
        }
        if (StringUtils.isBlank(legacyPasswordAesKey)) {
            return false;
        }
        return rawPassword.equals(LegacyAesPasswordDecoder.decode(encodedPassword, legacyPasswordAesKey));
    }

    private boolean isBcryptHash(String encodedPassword) {
        return encodedPassword != null
                && (encodedPassword.startsWith("$2a$")
                || encodedPassword.startsWith("$2b$")
                || encodedPassword.startsWith("$2y$"));
    }
}
