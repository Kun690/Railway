package com.life.bank.palm.dao.rail;

import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface RailRosterMapper {
    List<RailScope> scopes(@Param("actor") int actor);

    boolean hasScope(@Param("actor") int actor, @Param("project") int project, @Param("section") int section);

    List<RailPerson> people(@Param("actor") int actor, @Param("project") int project,
                            @Param("section") int section, @Param("offset") long offset, @Param("limit") int limit);

    int countPeople(@Param("actor") int actor, @Param("project") int project, @Param("section") int section);

    RailPerson person(@Param("actor") int actor, @Param("project") int project,
                      @Param("section") int section, @Param("id") int id);
}
