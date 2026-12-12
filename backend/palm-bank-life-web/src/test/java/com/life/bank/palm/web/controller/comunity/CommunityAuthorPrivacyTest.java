package com.life.bank.palm.web.controller.comunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.bo.CommentBO;
import com.life.bank.palm.web.controller.comunity.convertor.CommunityPostVoConvertor;
import com.life.bank.palm.web.controller.comunity.vo.CommentVO;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CommunityAuthorPrivacyTest {

    @Test
    void shouldOnlyExposePublicCommentAuthorFields() throws Exception {
        UserPO author = new UserPO();
        author.setId(7);
        author.setNickname("演示用户");
        author.setPhone("sensitive-phone");
        author.setEmail("sensitive-email");
        author.setCardId("sensitive-card");
        author.setBalance("sensitive-balance");
        CommentBO comment = new CommentBO();
        comment.setCommentUser(author);

        CommentVO converted = CommunityPostVoConvertor.INSTANCE
                .toCommentVOs(Collections.singletonList(comment)).get(0);
        String json = new ObjectMapper().writeValueAsString(converted);

        assertEquals("演示用户", converted.getCommentUser().getNickname());
        assertFalse(json.contains("sensitive-"));
        assertFalse(json.contains("phone"));
        assertFalse(json.contains("email"));
        assertFalse(json.contains("cardId"));
        assertFalse(json.contains("balance"));
    }
}
