package com.life.bank.palm.service.community.social;

import com.life.bank.palm.dao.rail.RailCaseScope;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Locale;
import java.util.stream.Collectors;

public final class SocialKeys {
    private SocialKeys() { }
    public static String fingerprint(Collection<Integer> ids) {
        String content = RailCaseScope.selectionPrefix() + ids.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder();
            for (byte b : hash) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return value.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    public static String follows(Integer userId, Collection<Integer> ids) {
        return RailCaseScope.projectPrefix() + "community:following:{social}:" + userId + ":" + fingerprint(ids);
    }
    public static String timeline(Integer userId, long revision) {
        return RailCaseScope.selectionPrefix() + "community:timeline:{author-" + userId + "}:v" + revision;
    }
}
