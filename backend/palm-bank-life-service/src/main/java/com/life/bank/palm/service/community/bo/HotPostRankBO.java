package com.life.bank.palm.service.community.bo;

import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class HotPostRankBO {

    private final CommunityPostPO post;
    private final int rank;
    private final double heatScore;
}
