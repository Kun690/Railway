package com.life.bank.palm.web.config;

import com.life.bank.palm.web.controller.rail.RailCaseController;
import com.life.bank.palm.web.controller.rail.RailReportController;
import com.life.bank.palm.web.controller.rail.RailSocialController;
import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.dao.rail.RailRosterMapper;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import java.util.Map;
import com.life.bank.palm.web.controller.rail.RailResourceController;
import com.life.bank.palm.web.controller.rail.RailTrainingController;
import com.life.bank.palm.web.controller.rail.RailRosterController;
import com.life.bank.palm.web.controller.rail.RailStockController;
import com.life.bank.palm.web.controller.user.UserController;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

@Configuration
@Profile("railway")
public class RailwayRoutesConfig implements WebMvcConfigurer {
    private static final Set<String> IDENTITY = new HashSet<>(Arrays.asList(
            "/user/register", "/user/login", "/user/logout", "/user/info/me",
            "/user/update/my-info", "/user/update/password"));

    private static final String AUTHORIZED_STREAM = RailwayRoutesConfig.class.getName() + ".sse";
    private final RailRosterMapper roster;
    public RailwayRoutesConfig(RailRosterMapper roster) { this.roster = roster; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AsyncHandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (CorsUtils.isPreFlightRequest(request)) return true;
                // Spring dispatches an already committed emitter once more to complete the response.
                if (request.getDispatcherType() == javax.servlet.DispatcherType.ASYNC && response.isCommitted()
                        && Boolean.TRUE.equals(request.getAttribute(AUTHORIZED_STREAM))) return true;
                if (handler instanceof HandlerMethod) {
                    Class<?> type = ((HandlerMethod) handler).getBeanType();
                    if (RailCaseController.class.isAssignableFrom(type) || RailSocialController.class.isAssignableFrom(type)
                            || RailReportController.class.isAssignableFrom(type)) {
                        Map<?,?> vars = (Map<?,?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
                        int project = Integer.parseInt((String) vars.get("project"));
                        int section = Integer.parseInt((String) vars.get("section"));
                        Integer actor = RequestContextUtil.getCurrentUserId();
                        if (actor == null || !roster.hasScope(actor, project, section))
                            throw new CommonBizException("无权进入此项目标段");
                        if (RailReportController.class.isAssignableFrom(type) && "connect".equals(((HandlerMethod)handler).getMethod().getName()))
                            request.setAttribute(AUTHORIZED_STREAM, Boolean.TRUE);
                        RailCaseScope.open(new RailCaseScope(project, section, actor));
                        response.setHeader("Cache-Control", "private, no-store");
                        return true;
                    }
                    if (RailRosterController.class.isAssignableFrom(type) || RailStockController.class.isAssignableFrom(type)
                            || RailTrainingController.class.isAssignableFrom(type) || RailResourceController.class.isAssignableFrom(type)
                            || (UserController.class.isAssignableFrom(type)
                                && IDENTITY.contains(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)))) {
                        response.setHeader("Cache-Control", "private, no-store");
                        return true;
                    }
                }
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return false;
            }
            @Override
            public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
                RailCaseScope.clear();
            }
            @Override
            public void afterConcurrentHandlingStarted(HttpServletRequest req, HttpServletResponse res, Object handler) {
                RailCaseScope.clear();
            }
        }).order(10);
    }
}
