package com.life.bank.palm.web.util;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 请求链路标识工具。仅接受适合写入 HTTP 响应头和日志的安全字符，
 * 防止调用方传入换行符等内容污染日志。
 */
public final class RequestTraceUtil {

    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    public static final String TRACE_ID_MDC_KEY = "traceId";

    private static final int MAX_REQUEST_ID_LENGTH = 128;
    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9._:-]+");

    private RequestTraceUtil() {
    }

    public static String resolveRequestId(String candidate) {
        if (StringUtils.isNotBlank(candidate)) {
            String trimmed = candidate.trim();
            if (trimmed.length() <= MAX_REQUEST_ID_LENGTH && SAFE_REQUEST_ID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return newRequestId();
    }

    public static String newRequestId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static void bind(String requestId) {
        MDC.put(TRACE_ID_MDC_KEY, requestId);
    }

    public static String currentRequestId() {
        return MDC.get(TRACE_ID_MDC_KEY);
    }

    public static void clear() {
        MDC.remove(TRACE_ID_MDC_KEY);
    }
}
