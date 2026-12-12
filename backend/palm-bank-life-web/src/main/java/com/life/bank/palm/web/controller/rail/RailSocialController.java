package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.service.community.CommunityFeedService;
import com.life.bank.palm.service.community.CommunityFollowService;
import com.life.bank.palm.web.controller.comunity.CommunitySocialController;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@Profile("railway")
@RestController
@RequestMapping(RailCaseController.BASE)
public class RailSocialController extends CommunitySocialController {
    public RailSocialController(CommunityFollowService follows, CommunityFeedService feed) { super(follows, feed); }
}
