package com.life.bank.palm.web.controller.comunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.CommunityFollowService;
import com.life.bank.palm.service.community.bo.SocialUserBO;
import com.life.bank.palm.web.anotations.LoginRequired;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class CommunitySocialControllerTest {
    @Test void allSocialEndpointsRequireLogin() {
        int endpoints = 0;
        for (java.lang.reflect.Method method : CommunitySocialController.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PostMapping.class)
                    || method.isAnnotationPresent(DeleteMapping.class)) {
                assertTrue(method.isAnnotationPresent(LoginRequired.class), method.getName()); endpoints++;
            }
        }
        assertEquals(6, endpoints);
    }
    @Test void postsKeepLongIdsAsStringsAndAuthorsArePublicAllowList() throws Exception {
        CommunityFollowService service = mock(CommunityFollowService.class);
        CommunityPostPO post = new CommunityPostPO(); post.setId(9007199254740993L); post.setUserId(8);
        SocialUserBO author = new SocialUserBO(); author.setId(8); author.setNickname("公开昵称");
        when(service.authors(Collections.singletonList(post))).thenReturn(Collections.singletonMap(8, author));
        String json = new ObjectMapper().writeValueAsString(CommunitySocialController.publicPosts(Collections.singletonList(post), service));
        assertTrue(json.contains("\"id\":\"9007199254740993\"")); assertTrue(json.contains("公开昵称"));
        assertFalse(json.contains("phone")); assertFalse(json.contains("cardId")); assertFalse(json.contains("password"));
    }
}
