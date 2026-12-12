package com.life.bank.palm.dao.rail;

import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.util.List;

public interface RailStockMapper {
    List<StockItem> visible(@Param("project") int project, @Param("actor") int actor);
    StockItem writable(@Param("project") int project, @Param("actor") int actor, @Param("id") int id);
    Integer lockStock(@Param("project") int project, @Param("id") int id);
    int deduct(@Param("id") int id, @Param("quantity") BigDecimal quantity);
    int credit(@Param("id") int id, @Param("quantity") BigDecimal quantity);
    StockMovement byToken(@Param("token") String token);
    StockMovement byDocument(@Param("project") int project, @Param("line") String line);
    StockMovement visibleMovement(@Param("project") int project, @Param("actor") int actor, @Param("requestNo") String requestNo);
    int insert(StockMovement movement);
    List<StockMovement> movements(@Param("project") int project, @Param("actor") int actor,
        @Param("stock") Integer stock, @Param("kind") String kind, @Param("start") String start,
        @Param("end") String end, @Param("offset") long offset, @Param("limit") int limit);
    int countMovements(@Param("project") int project, @Param("actor") int actor,
        @Param("stock") Integer stock, @Param("kind") String kind, @Param("start") String start, @Param("end") String end);
    List<Integer> projects();
    Integer lockProject(@Param("project") int project);
    int clearDays(@Param("project") int project);
    int rebuildDays(@Param("project") int project);
    int markRefresh(@Param("project") int project);
    String refreshedAt(@Param("project") int project);
    int stockCount(@Param("project") int project, @Param("spec") int spec);
    List<StockDay> days(@Param("project") int project,@Param("spec") int spec,@Param("stock") Integer stock);
}
