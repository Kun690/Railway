package com.life.bank.palm.service.community.bo;

import lombok.Data;

@Data
public class PostInteractionBO {
    private String postId;
    private boolean liked;
    private Integer collectId;
    private int commentCount;

    public PostInteractionBO(Long postId) {
        this.postId = String.valueOf(postId);
    }
}
