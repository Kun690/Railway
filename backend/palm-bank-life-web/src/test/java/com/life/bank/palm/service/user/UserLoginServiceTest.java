package com.life.bank.palm.service.user;

import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.mapper.UserTokenMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class UserLoginServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private UserTokenMapper userTokenMapper;
    @AfterEach
    void tearDown() {
        RequestContextUtil.clearContext();
    }

    @Test
    void shouldStoreBcryptPasswordOnRegistrationWithoutVerificationCode() {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "userTokenMapper", userTokenMapper);
        String phone = "13800138000";
        when(userMapper.insertSelective(any(UserPO.class))).thenAnswer(invocation -> {
            UserPO inserted = invocation.getArgument(0);
            inserted.setId(7);
            return 1;
        });
        when(userTokenMapper.updateIsDeleteByUserIdAndPlatform(anyInt(), anyInt(), anyInt())).thenReturn(1);
        when(userTokenMapper.insertSelective(any())).thenReturn(1);

        String token = service.register(phone, "safe-password");

        ArgumentCaptor<UserPO> captor = ArgumentCaptor.forClass(UserPO.class);
        verify(userMapper).insertSelective(captor.capture());
        String storedPassword = captor.getValue().getPassword();
        assertNotNull(token);
        assertFalse(token.isEmpty());
        assertTrue(storedPassword.startsWith("$2"));
        assertFalse(storedPassword.contains("safe-password"));
        assertEquals("", captor.getValue().getLogo(), "新用户使用本地默认头像，不保存外部个人头像地址");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ascii", "chinese", "emoji", "mixed"})
    void shouldRejectNewPasswordsOver72Utf8BytesBeforeAnyDatabaseWrite(String kind) {
        UserLoginService service = service();
        String password = "ascii".equals(kind) ? StringUtils.repeat("a", 73)
                : "chinese".equals(kind) ? StringUtils.repeat("中", 25)
                : "emoji".equals(kind) ? StringUtils.repeat("\uD83D\uDE00", 19)
                : StringUtils.repeat("中", 24) + "a";
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        RequestContextUtil.initUser(currentUser);

        CommonBizException registration = assertThrows(CommonBizException.class,
                () -> service.register("13800138000", password));
        CommonBizException change = assertThrows(CommonBizException.class,
                () -> service.changePassword("old-password", password));

        assertEquals("密码的 UTF-8 编码不能超过72字节", registration.getMessage());
        assertEquals(registration.getMessage(), change.getMessage());
        verifyNoInteractions(userMapper, userTokenMapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ascii", "chinese", "emoji"})
    void shouldAcceptExactly72Utf8BytesOnRegistration(String kind) {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        String password = "ascii".equals(kind) ? StringUtils.repeat("a", 72)
                : "chinese".equals(kind) ? StringUtils.repeat("中", 24)
                : StringUtils.repeat("\uD83D\uDE00", 18);
        when(userMapper.insertSelective(any(UserPO.class))).thenAnswer(invocation -> {
            UserPO inserted = invocation.getArgument(0);
            inserted.setId(7);
            return 1;
        });

        assertNotNull(service().register("13800138000", password));

        ArgumentCaptor<UserPO> inserted = ArgumentCaptor.forClass(UserPO.class);
        verify(userMapper).insertSelective(inserted.capture());
        assertTrue(new BCryptPasswordEncoder().matches(password, inserted.getValue().getPassword()));
    }

    @Test
    void shouldKeepExistingLongBcryptPasswordLoginCompatibleAndAllowSafePasswordChange() {
        String legacyPassword = StringUtils.repeat("中", 24) + "a";
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        currentUser.setPassword(new BCryptPasswordEncoder().encode(legacyPassword));
        when(userMapper.selectOneByPhoneAndIsDelete("13800138000", 0)).thenReturn(currentUser);
        UserLoginService service = service();

        assertNotNull(service.login("13800138000", legacyPassword));
        verify(userMapper, never()).updatePasswordById(anyInt(), anyString());

        when(userMapper.selectOneByIdAndIsDelete(7, 0)).thenReturn(currentUser);
        when(userMapper.updatePasswordById(anyInt(), anyString())).thenReturn(1);
        assertNotNull(service.changePassword(legacyPassword, "safe-new-password"));
        assertTrue(new BCryptPasswordEncoder().matches("safe-new-password", currentUser.getPassword()));
        assertFalse(new BCryptPasswordEncoder().matches(legacyPassword, currentUser.getPassword()));
    }

    @Test
    void shouldNotSilentlyMigrateLongLegacyAesPasswordToTruncatedBcrypt() throws Exception {
        String legacyPassword = StringUtils.repeat("中", 24) + "a";
        // 虚构兼容密钥，不读取配置或真实账号。
        String dummyKey = "0123456789abcdef";
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        String encoded = legacyPasswordFixture(legacyPassword, dummyKey);
        assertNotNull(encoded);
        currentUser.setPassword(encoded);
        when(userMapper.selectOneByPhoneAndIsDelete("13800138000", 0)).thenReturn(currentUser);
        UserLoginService service = service();
        ReflectionTestUtils.setField(service, "legacyPasswordAesKey", dummyKey);

        assertNotNull(service.login("13800138000", legacyPassword));

        assertEquals(encoded, currentUser.getPassword());
        verify(userMapper, never()).updatePasswordById(anyInt(), anyString());
    }

    @Test
    void shouldMigrateSafeLengthLegacyAesPasswordToBcryptAfterSuccessfulLogin() throws Exception {
        String password = "legacy-中文-password";
        String dummyKey = "0123456789abcdef";
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        currentUser.setPassword(legacyPasswordFixture(password, dummyKey));
        when(userMapper.selectOneByPhoneAndIsDelete("13800138000", 0)).thenReturn(currentUser);
        when(userMapper.updatePasswordById(eq(7), anyString())).thenReturn(1);
        UserLoginService service = service();
        ReflectionTestUtils.setField(service, "legacyPasswordAesKey", dummyKey);

        assertNotNull(service.login("13800138000", password));

        ArgumentCaptor<String> migrated = ArgumentCaptor.forClass(String.class);
        verify(userMapper).updatePasswordById(eq(7), migrated.capture());
        assertTrue(migrated.getValue().startsWith("$2"));
        assertTrue(new BCryptPasswordEncoder().matches(password, migrated.getValue()));
        assertEquals(migrated.getValue(), currentUser.getPassword());
        verify(userTokenMapper).insertSelective(any());
    }

    @Test
    void shouldRejectWrongLegacyAesPasswordWithoutMigratingOrCreatingToken() throws Exception {
        String dummyKey = "0123456789abcdef";
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        String encoded = legacyPasswordFixture("legacy-password", dummyKey);
        currentUser.setPassword(encoded);
        when(userMapper.selectOneByPhoneAndIsDelete("13800138000", 0)).thenReturn(currentUser);
        UserLoginService service = service();
        ReflectionTestUtils.setField(service, "legacyPasswordAesKey", dummyKey);

        CommonBizException failure = assertThrows(CommonBizException.class,
                () -> service.login("13800138000", "wrong-password"));

        assertEquals("密码错误", failure.getMessage());
        assertEquals(encoded, currentUser.getPassword());
        verify(userMapper, never()).updatePasswordById(anyInt(), anyString());
        verifyNoInteractions(userTokenMapper);
    }

    /** 仅为单元测试构造历史密文，不作为业务密码存储入口。 */
    private String legacyPasswordFixture(String password, String dummyKey) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dummyKey.getBytes(StandardCharsets.UTF_8), "AES"));
        return Base64.getEncoder().encodeToString(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)));
    }

    private UserLoginService service() {
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "userTokenMapper", userTokenMapper);
        return service;
    }

    @Test
    void shouldRejectRegistrationIfGeneratedUserIdIsMissing() {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "userTokenMapper", userTokenMapper);
        when(userMapper.insertSelective(any(UserPO.class))).thenReturn(1);

        assertThrows(CommonBizException.class,
                () -> service.register("13800138000", "safe-password"));
        verify(userTokenMapper, never()).insertSelective(any());
    }

    @Test
    void shouldRequireCurrentPasswordAndRotateTokenOnPasswordChange() {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "userTokenMapper", userTokenMapper);
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        currentUser.setPassword(new BCryptPasswordEncoder().encode("old-password"));
        RequestContextUtil.initUser(currentUser);
        when(userMapper.selectOneByIdAndIsDelete(7, 0)).thenReturn(currentUser);
        when(userMapper.updatePasswordById(anyInt(), anyString())).thenReturn(1);

        String token = service.changePassword("old-password", "new-password");

        assertNotNull(token);
        assertTrue(new BCryptPasswordEncoder().matches("new-password", currentUser.getPassword()));
        verify(userTokenMapper).updateIsDeleteByUserIdAndPlatform(1, 7, 1);
        verify(userTokenMapper).insertSelective(any());
    }

    @Test
    void shouldRejectWrongCurrentPasswordWithoutWriting() {
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        currentUser.setPassword(new BCryptPasswordEncoder().encode("old-password"));
        RequestContextUtil.initUser(currentUser);
        when(userMapper.selectOneByIdAndIsDelete(7, 0)).thenReturn(currentUser);

        assertThrows(CommonBizException.class,
                () -> service.changePassword("wrong-password", "new-password"));
        verify(userMapper, never()).updatePasswordById(anyInt(), anyString());
    }

    @Test
    void shouldUpdateOnlyProfileFieldsAndReturnLatestBalance() {
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        RequestContextUtil.initUser(currentUser);

        UserPO request = new UserPO();
        request.setId(99);
        request.setNickname(" 新昵称 ");
        request.setSchoolName(" 测试学校 ");
        request.setEmail(" demo@example.com ");
        request.setGender(0);
        request.setCardId("FORGED-CARD");
        request.setBalance("999.00");
        UserPO reloaded = new UserPO();
        reloaded.setId(7);
        reloaded.setBalance("0.60");
        when(userMapper.updateProfileById(any(UserPO.class))).thenReturn(1);
        when(userMapper.selectOneByIdAndIsDelete(7, 0)).thenReturn(reloaded);

        UserPO result = service.updateAccount(request);

        ArgumentCaptor<UserPO> captor = ArgumentCaptor.forClass(UserPO.class);
        verify(userMapper).updateProfileById(captor.capture());
        UserPO profile = captor.getValue();
        assertEquals(7, profile.getId());
        assertEquals("新昵称", profile.getNickname());
        assertEquals("测试学校", profile.getSchoolName());
        assertEquals("demo@example.com", profile.getEmail());
        assertEquals(0, profile.getGender());
        assertNull(profile.getCardId());
        assertNull(profile.getBalance());
        assertEquals("0.60", result.getBalance());
        verify(userMapper, never()).updateSelective(any(UserPO.class));
    }

    @Test
    void shouldRejectInvalidProfileGenderWithoutWriting() {
        UserLoginService service = new UserLoginService();
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        RequestContextUtil.initUser(currentUser);
        UserPO request = new UserPO();
        request.setNickname("测试昵称");
        request.setGender(2);

        assertThrows(CommonBizException.class, () -> service.updateAccount(request));
        verify(userMapper, never()).updateProfileById(any(UserPO.class));
    }
}
