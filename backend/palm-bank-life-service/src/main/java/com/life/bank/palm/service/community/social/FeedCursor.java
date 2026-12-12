package com.life.bank.palm.service.community.social;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import lombok.Data;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

@Data
public class FeedCursor {
    private int userId;
    private String relationFingerprint;
    private long snapshotMaxId;
    private long snapshotTime;
    private long beforeTime;
    private long beforeId;

    public static String member(long time, long id) {
        return String.format(Locale.ROOT, "%019d:%019d", time, id);
    }
    public static String member(CommunityPostPO post) { return member(post.getCreateTime().getTime(), post.getId()); }
    public String boundary() { return member(beforeTime, beforeId); }
    public void advance(CommunityPostPO post) { beforeTime = post.getCreateTime().getTime(); beforeId = post.getId(); }
    public String encode() {
        String value = "1|" + userId + "|" + relationFingerprint + "|" + snapshotMaxId + "|"
                + snapshotTime + "|" + beforeTime + "|" + beforeId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
    }
    public static FeedCursor decode(String value, int currentUserId, String relationFingerprint) {
        FeedCursor cursor = new FeedCursor();
        try {
            if (value.length() > 300 || !value.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException();
            String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.US_ASCII).split("\\|", -1);
            if (parts.length != 7 || !"1".equals(parts[0]) || !parts[2].matches("[0-9a-f]{64}")) throw new IllegalArgumentException();
            cursor.userId = Integer.parseInt(parts[1]); cursor.relationFingerprint = parts[2];
            cursor.snapshotMaxId = Long.parseLong(parts[3]); cursor.snapshotTime = Long.parseLong(parts[4]);
            cursor.beforeTime = Long.parseLong(parts[5]); cursor.beforeId = Long.parseLong(parts[6]);
            if (cursor.userId != currentUserId || cursor.snapshotMaxId <= 0 || cursor.beforeId <= 0
                    || cursor.beforeTime < 0 || cursor.beforeTime > cursor.snapshotTime
                    || cursor.snapshotTime > 253402300799000L || cursor.snapshotTime < 0) throw new IllegalArgumentException();
        } catch (IllegalArgumentException malformed) { throw new CommonBizException("信息流游标不合法，请刷新列表"); }
        if (!relationFingerprint.equals(cursor.relationFingerprint))
            throw new CommonBizException("关注关系已变化，请刷新关注动态");
        return cursor;
    }
}
