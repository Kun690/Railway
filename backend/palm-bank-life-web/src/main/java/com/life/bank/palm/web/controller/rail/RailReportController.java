package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.dao.rail.RailRosterMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.rail.RailDailyReportService;
import com.life.bank.palm.service.search.SearchAllService;
import com.life.bank.palm.service.user.UserLoginService;
import com.life.bank.palm.web.interceptor.WebUserRequestContextInterceptor;
import com.life.bank.palm.web.sse.*;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import org.springframework.beans.factory.annotation.Value;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import javax.servlet.http.HttpServletRequest;
import java.util.*;

@RestController
@Profile("railway")
@RequiredArgsConstructor
@RequestMapping("/rail/projects/{project}/sections/{section}")
public class RailReportController {
    private final RailDailyReportService reports;
    private final SearchAllService search;
    private final RailRosterMapper roster;
    private final UserLoginService identity;
    private final SseEmitterService sse;
    @Value("${app.cookie.name}") private String cookieName;

    @GetMapping("/search/{category}")
    public CommonResponse<PageResult<?>> search(@PathVariable String category, @RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="10") int size) {
        return CommonResponse.buildSuccess(search.railway(category,q,page,size));
    }

    @GetMapping("/report/yesterday")
    public CommonResponse<Map<String,Object>> yesterday() {
        RailCaseScope scope=RailCaseScope.current();
        return CommonResponse.buildSuccess(reports.yesterday(scope.getActor(),scope.getProject(),scope.getSection()));
    }

    @GetMapping("/report/yesterday/{kind}")
    public CommonResponse<Map<String,Object>> evidence(@PathVariable String kind,@RequestParam String date,
            @RequestParam(defaultValue="1") int page) {
        RailCaseScope scope=RailCaseScope.current();
        return CommonResponse.buildSuccess(reports.evidence(scope.getActor(),scope.getProject(),scope.getSection(),date,kind,page));
    }

    private RailStreamBinding binding(UUID stream, HttpServletRequest request, boolean report) {
        RailCaseScope scope=RailCaseScope.current();
        int actor=scope.getActor(), project=scope.getProject(), section=scope.getSection();
        String token=WebUserRequestContextInterceptor.parseToken(request.getCookies(),cookieName);
        String authority=report ? reports.authority(actor,project,section) : null;
        return new RailStreamBinding(project,section,stream,token,() -> {
            UserPO user=identity.parseUserByToken(token);
            return user!=null && user.getId()==actor && roster.hasScope(actor,project,section)
                    && (!report || authority.equals(reports.authority(actor,project,section)));
        });
    }

    @GetMapping(path="/ai/{stream}/connect",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter connect(@PathVariable UUID stream,HttpServletRequest request) {
        return sse.connect(binding(stream,request,false));
    }
    @PostMapping("/ai/{stream}/un-connect")
    public CommonResponse<Boolean> disconnect(@PathVariable UUID stream,HttpServletRequest request) {
        sse.disconnect(binding(stream,request,false));
        return CommonResponse.buildSuccess(true);
    }
    @PostMapping("/ai/{stream}/send-question")
    public CommonResponse<Boolean> question(@PathVariable UUID stream,HttpServletRequest request,
            @RequestBody List<DeepSeekRequest.Message> messages) {
        sse.sendAndReceiveMessage(messages,binding(stream,request,false));
        return CommonResponse.buildSuccess(true);
    }
    @PostMapping("/ai/{stream}/daily-reconciliation")
    public CommonResponse<Boolean> generate(@PathVariable UUID stream,HttpServletRequest request) {
        RailStreamBinding connection=binding(stream,request,true);
        sse.sendAndReceiveMessage(DailyReconciliationPromptBuilder.railway(yesterday().getData()),connection);
        return CommonResponse.buildSuccess(true);
    }
}
