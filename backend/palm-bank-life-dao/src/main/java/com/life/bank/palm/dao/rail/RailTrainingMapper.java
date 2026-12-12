package com.life.bank.palm.dao.rail;

import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface RailTrainingMapper {
    List<RailActivity> activities(@Param("project") int project, @Param("section") int section);
    RailActivity activity(@Param("id") long id);
    int eligible(@Param("actor") int actor, @Param("project") int project, @Param("section") int section,
                 @Param("role") String role);
    Integer boundPerson(@Param("actor") int actor, @Param("project") int project, @Param("section") int section);
    int bindClaim(@Param("event") String event, @Param("person") int person);
    void createActivity(RailActivity activity);
    void configure(@Param("a") RailActivity activity, @Param("actor") int actor);
    List<Map<String,Object>> candidates(@Param("a") RailActivity activity);
    int attendance(@Param("a") RailActivity activity, @Param("person") int person,
                   @Param("day") LocalDate day, @Param("content") String content, @Param("grade") String grade,
                   @Param("resource") Integer resource, @Param("actor") int actor);
    List<Map<String,Object>> history(@Param("person") int person, @Param("project") int project);
    List<RailResource> resources(@Param("project") int project, @Param("visibility") String visibility);
    RailResource resource(@Param("project") int project, @Param("id") int id);
    int visibleResource(@Param("project") int project, @Param("id") int id);
    void upload(@Param("project") int project, @Param("section") int section,
                @Param("file") RailResource file, @Param("actor") int actor);
}
