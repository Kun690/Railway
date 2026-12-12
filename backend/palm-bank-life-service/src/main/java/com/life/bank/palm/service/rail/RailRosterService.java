package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.rail.RailPerson;
import com.life.bank.palm.dao.rail.RailRosterMapper;
import com.life.bank.palm.dao.rail.RailScope;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class RailRosterService {
    private final RailRosterMapper mapper;

    public RailRosterService(RailRosterMapper mapper) {
        this.mapper = mapper;
    }

    public List<RailScope> scopes() {
        return mapper.scopes(RequestContextUtil.getCurrentUserId());
    }

    @Transactional(readOnly = true)
    public PageResult<RailPerson> people(int project, int section, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new CommonBizException("页码须为正数，每页最多 100 人");
        }
        int actor = RequestContextUtil.getCurrentUserId();
        if (!mapper.hasScope(actor, project, section)) {
            throw new CommonBizException("无此标段的访问权限");
        }
        return PageResult.buildByResult(mapper.countPeople(actor, project, section), page, size,
                mapper.people(actor, project, section, (long) (page - 1) * size, size));
    }

    public RailPerson person(int project, int section, int id) {
        RailPerson result = mapper.person(RequestContextUtil.getCurrentUserId(), project, section, id);
        if (result == null) {
            throw new CommonBizException("档案不存在或无权查看");
        }
        return result;
    }
}
