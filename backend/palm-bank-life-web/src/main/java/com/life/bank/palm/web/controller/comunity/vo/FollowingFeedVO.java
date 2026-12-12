package com.life.bank.palm.web.controller.comunity.vo;

import lombok.Data;
import java.util.List;

@Data
public class FollowingFeedVO {
    private List<CommunityPostVo> result;
    private boolean hasMore;
    private String nextCursor;
}
