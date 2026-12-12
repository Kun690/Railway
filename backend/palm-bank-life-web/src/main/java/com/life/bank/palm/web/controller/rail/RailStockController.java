package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.rail.StockItem;
import com.life.bank.palm.dao.rail.StockMovement;
import com.life.bank.palm.service.rail.*;
import com.life.bank.palm.web.anotations.LoginRequired;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController
@Profile("railway")
@RequestMapping("/rail/projects/{project}")
public class RailStockController {
    private final RailStockService stockService;
    private final RailStockBoardService board;

    public RailStockController(RailStockService stockService, RailStockBoardService board) {
        this.stockService = stockService;
        this.board = board;
    }

    @GetMapping("/stocks")
    @LoginRequired
    public CommonResponse<List<StockItem>> stocks(@PathVariable int project) {
        return CommonResponse.buildSuccess(stockService.stocks(project));
    }

    @GetMapping("/stock-token")
    @LoginRequired
    public CommonResponse<String> token(@PathVariable int project) {
        return CommonResponse.buildSuccess(stockService.token(project));
    }

    @PostMapping("/stock-movements")
    @LoginRequired
    public CommonResponse<StockMovement> submit(@PathVariable int project, @RequestBody StockCommand cmd) {
        return CommonResponse.buildSuccess(stockService.submit(project, cmd));
    }

    @GetMapping("/stock-movements")
    @LoginRequired
    public CommonResponse<PageResult<StockMovement>> movements(@PathVariable int project,
            @RequestParam(required=false) Integer stock, @RequestParam(required=false) String kind,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return CommonResponse.buildSuccess(stockService.movements(project, stock, kind, start, end, page, size));
    }

    @GetMapping("/stock-movements/{requestNo}")
    @LoginRequired
    public CommonResponse<StockMovement> movement(@PathVariable int project, @PathVariable String requestNo) {
        return CommonResponse.buildSuccess(stockService.movement(project, requestNo));
    }

    @GetMapping("/stock-board")
    @LoginRequired
    public CommonResponse<StockReport> report(@PathVariable int project, @RequestParam int spec,
                                              @RequestParam(required=false) Integer stock) {
        return CommonResponse.buildSuccess(board.report(project, spec, stock));
    }

    @PostMapping("/stock-board/refresh")
    @LoginRequired
    public CommonResponse<Boolean> refresh(@PathVariable int project) {
        if (stockService.stocks(project).isEmpty()) throw new CommonBizException("无此项目库位权限");
        board.refresh(project);
        return CommonResponse.buildSuccess(true);
    }
}
