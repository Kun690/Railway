package com.life.bank.palm.service.community.bo;

import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import lombok.Data;
import java.util.List;

@Data
public class FollowingFeedBO {
    private List<CommunityPostPO> result;
    private boolean hasMore;
    private String nextCursor;
}
