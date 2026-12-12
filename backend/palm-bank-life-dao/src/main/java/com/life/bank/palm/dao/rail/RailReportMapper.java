package com.life.bank.palm.dao.rail;

import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface RailReportMapper {
    List<Map<String,Object>> searchPeople(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("q") String q, @Param("offset") long offset, @Param("limit") int limit);
    int countPeople(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("q") String q);
    List<Map<String,Object>> searchMovements(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("q") String q, @Param("offset") long offset, @Param("limit") int limit);
    int countMovements(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("q") String q);
    List<Integer> reportingSections(@Param("actor") int actor, @Param("project") int project, @Param("section") int section);
    List<Map<String,Object>> stockDay(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("day") LocalDate day);
    Map<String,Object> trainingDay(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("day") LocalDate day);
    List<Map<String,Object>> evidence(@Param("actor") int actor, @Param("project") int project, @Param("section") int section, @Param("day") LocalDate day,
            @Param("kind") String kind, @Param("offset") long offset);
}
