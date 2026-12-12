package com.life.bank.palm.service.user.utils;

import org.apache.commons.lang3.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 仅解码历史 AES 密码以兼容旧账号；新密码由 UserLoginService 使用 BCrypt 保存。
 * Base64 只是历史密文的编码格式，不是第二次加密。
 */
public final class LegacyAesPasswordDecoder {

    private LegacyAesPasswordDecoder() {
    }

    /**
     * 保留旧格式、16 字符密钥及失败返回 null 的兼容约定，不提供新密码加密入口。
     */
    public static String decode(String encodedPassword, String key) {
        if (StringUtils.isEmpty(key)) {
            throw new RuntimeException("key不能为空");
        }
        if (encodedPassword == null || key.length() != 16) {
            return null;
        }
        try {
            SecretKeySpec keySpec = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            byte[] encrypted = Base64.getDecoder().decode(encodedPassword);
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return null;
        }
    }
}
