package com.life.bank.palm.web.interceptor;


import com.life.bank.palm.service.user.UserLoginService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.constant.LoginConstant;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.web.util.RequestTraceUtil;
import io.micrometer.core.lang.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 维护者：lkl
 * @date: 2021-09-10
 * @desc:
 */
@Slf4j
@Component
public class WebUserRequestContextInterceptor implements AsyncHandlerInterceptor {

    private static final String REQUEST_ID_ATTRIBUTE = WebUserRequestContextInterceptor.class.getName() + ".requestId";
    private static final String REQUEST_START_NANOS_ATTRIBUTE = WebUserRequestContextInterceptor.class.getName() + ".startNanos";

    @Value("${app.cookie.name:palm-bank-token}")
    private String cookieName = LoginConstant.COOKIE_NAME;

    @Autowired
    private UserLoginService userService;

    @Override
    public boolean preHandle(HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull Object handler) {
        String requestId = (String) request.getAttribute(REQUEST_ID_ATTRIBUTE);
        if (requestId == null) {
            requestId = RequestTraceUtil.resolveRequestId(request.getHeader(RequestTraceUtil.REQUEST_ID_HEADER));
            request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
            request.setAttribute(REQUEST_START_NANOS_ATTRIBUTE, System.nanoTime());
        }
        RequestTraceUtil.bind(requestId);
        response.setHeader(RequestTraceUtil.REQUEST_ID_HEADER, requestId);

        String token = parseToken(request.getCookies(), cookieName);
        log.debug("请求携带登录凭证: {}", token != null);
        if (token != null) {
            this.addUserToThread(token);
        }
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                @NonNull Object handler, Exception ex) {
        String requestId = (String) request.getAttribute(REQUEST_ID_ATTRIBUTE);
        try {
            if (requestId != null) {
                RequestTraceUtil.bind(requestId);
            }
            log.info("http_request_completed requestId={}, method={}, uri={}, status={}, durationMs={}",
                    requestId, request.getMethod(), request.getRequestURI(), response.getStatus(), elapsedMillis(request));
        } finally {
            clearThreadContext();
        }
    }

    @Override
    public void afterConcurrentHandlingStarted(@NonNull HttpServletRequest request,
                                               @NonNull HttpServletResponse response,
                                               @NonNull Object handler) {
        // SSE 等异步请求会继续存活，但容器线程将立刻回到线程池，必须在此处清理。
        clearThreadContext();
    }

    private long elapsedMillis(HttpServletRequest request) {
        Object startNanos = request.getAttribute(REQUEST_START_NANOS_ATTRIBUTE);
        if (!(startNanos instanceof Long)) {
            return -1L;
        }
        return Math.max(0L, (System.nanoTime() - (Long) startNanos) / 1_000_000L);
    }

    private void clearThreadContext() {
        RequestContextUtil.clearContext();
        RequestTraceUtil.clear();
    }

    private void addUserToThread(String cookieValue) {
        UserPO userPO = userService.parseUserByToken(cookieValue);
        if (userPO == null) {
            return;
        }
        log.debug("登录凭证解析成功，userId: {}", userPO.getId());
        RequestContextUtil.initUser(userPO);
    }

    public static String parseToken(Cookie[] cookies) {
        return parseToken(cookies, LoginConstant.COOKIE_NAME);
    }

    public static String parseToken(Cookie[] cookies, String cookieName) {
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

}
