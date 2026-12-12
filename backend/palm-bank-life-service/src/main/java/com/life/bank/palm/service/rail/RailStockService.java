package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.rail.*;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.trade.TradeCoordination;
import com.life.bank.palm.service.trade.utils.MoneyUtils;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class RailStockService {
    // The client can edit a rejected document. Transient failures retain the original token and payload.
    private static final int DOCUMENT_REJECTED = 4201;
    private final RailStockMapper mapper;
    private final RedissonClient redis;
    private final TransactionTemplate writes;

    public RailStockService(RailStockMapper mapper, RedissonClient redis, PlatformTransactionManager transactions) {
        this.mapper = mapper;
        this.redis = redis;
        this.writes = new TransactionTemplate(transactions);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public List<StockItem> stocks(int project) {
        return mapper.visible(project, RequestContextUtil.getCurrentUserId());
    }

    public String token(int project) {
        if (stocks(project).stream().noneMatch(StockItem::isWritable)) throw denied();
        return TradeCoordination.issue(redis, tokenKey(project, RequestContextUtil.getCurrentUserId())).toString();
    }

    private static String tokenKey(int project, int actor) {
        return "rail:stock:token:" + project + ":" + actor;
    }

    public StockMovement submit(int project, StockCommand cmd) {
        validate(cmd);
        UserPO actor = RequestContextUtil.getCurrentUser();
        BigDecimal quantity = MoneyUtils.parsePositiveAmount(cmd.getQuantity());
        List<Integer> ids = Stream.of(cmd.getFromId(), cmd.getToId()).filter(Objects::nonNull)
                .sorted().collect(Collectors.toList());
        List<StockItem> visible = stocks(project);
        boolean transfer = "TRANSFER".equals(cmd.getKind());
        for (int id : ids) {
            if (visible.stream().noneMatch(s -> s.getId() == id && s.isWritable() && (!transfer || s.isTransferable()))) {
                throw denied();
            }
        }

        StockMovement existing = mapper.byToken(cmd.getToken());
        if (existing != null) return replay(existing, project, actor.getId(), cmd, quantity);
        try {
            return writes.execute(status -> TradeCoordination.withLocks(redis, "rail:stock:lock:%d", "库存", ids,
                    () -> apply(project, actor, cmd, quantity, ids)));
        } catch (DuplicateKeyException duplicate) {
            // A concurrent request can use the same key while locking different stock rows.
            // Its unique-key winner is visible after this transaction has rolled back.
            StockMovement winner = mapper.byToken(cmd.getToken());
            if (winner != null) return replay(winner, project, actor.getId(), cmd, quantity);
            throw documentConflict();
        }
    }

    private StockMovement apply(int project, UserPO actor, StockCommand cmd, BigDecimal qty, List<Integer> ids) {
        Map<Integer, StockItem> items = new HashMap<>();
        for (int id : ids) {
            if (mapper.lockStock(project, id) == null) throw denied();
        }
        for (int id : ids) {
            StockItem item = mapper.writable(project, actor.getId(), id);
            if (item == null || ("TRANSFER".equals(cmd.getKind()) && !item.isTransferable())) throw denied();
            if (!item.getSpecId().equals(cmd.getSpecId())) throw new CommonBizException(DOCUMENT_REJECTED, "库位规格或单位不一致");
            items.put(id, item);
        }
        StockMovement found = mapper.byToken(cmd.getToken());
        if (found != null) return replay(found, project, actor.getId(), cmd, qty);
        String key = tokenKey(project, actor.getId());
        Long token = Long.valueOf(cmd.getToken());
        if (!token.equals(redis.getBucket(key).get())) throw new CommonBizException(DOCUMENT_REJECTED, "操作 Token 已失效，请重新取号");
        if (mapper.byDocument(project, cmd.getDocumentLine()) != null) throw documentConflict();
        StockItem from = items.get(cmd.getFromId());
        StockItem to = items.get(cmd.getToId());
        if (from != null && mapper.deduct(from.getId(), qty) != 1) throw new CommonBizException(DOCUMENT_REJECTED, "可用结存不足");
        if (to != null && mapper.credit(to.getId(), qty) != 1) {
            throw new CommonBizException(DOCUMENT_REJECTED, "接收入账后将超过库存上限");
        }

        StockItem spec = from == null ? to : from;
        StockMovement row = new StockMovement();
        row.setProjectId(project);
        row.setActorId(actor.getId());
        row.setActorName(actor.getNickname());
        row.setRequestNo(cmd.getToken());
        row.setKind(cmd.getKind());
        row.setSpecId(spec.getSpecId());
        row.setSpecName(spec.getSpecName());
        row.setUnit(spec.getUnit());
        row.setFromId(cmd.getFromId());
        row.setFromName(from == null ? null : from.getDepotName());
        row.setToId(cmd.getToId());
        row.setToName(to == null ? null : to.getDepotName());
        row.setQuantity(qty.toPlainString());
        row.setSource(cmd.getSource());
        row.setDocumentLine(cmd.getDocumentLine());
        if (mapper.insert(row) != 1) throw new CommonBizException(DOCUMENT_REJECTED, "流水写入失败");
        TradeCoordination.consumeAfterCommit(redis, key, token);
        return mapper.byToken(cmd.getToken());
    }

    private static StockMovement replay(StockMovement row, int project, int actor, StockCommand cmd, BigDecimal qty) {
        if (row.getProjectId() != project || row.getActorId() != actor
                || !Objects.equals(row.getFromId(), cmd.getFromId()) || !Objects.equals(row.getToId(), cmd.getToId())
                || !row.getKind().equals(cmd.getKind()) || !row.getSpecId().equals(cmd.getSpecId())
                || !row.getSource().equals(cmd.getSource()) || !row.getDocumentLine().equals(cmd.getDocumentLine())
                || qty.compareTo(new BigDecimal(row.getQuantity())) != 0) {
            throw new CommonBizException(DOCUMENT_REJECTED, "请求号与原流水内容不符");
        }
        return row;
    }

    private static CommonBizException documentConflict() { return new CommonBizException(DOCUMENT_REJECTED, "本项目已登记该凭据行"); }
    private static CommonBizException denied() { return new CommonBizException(DOCUMENT_REJECTED, "无此库位的操作权限"); }

    private static void validate(StockCommand c) {
        if (c == null || c.getToken() == null || !c.getToken().matches("[1-9][0-9]{0,18}"))
            throw new CommonBizException(DOCUMENT_REJECTED, "操作 Token 格式错误");
        try { Long.parseLong(c.getToken()); } catch (NumberFormatException e) { throw new CommonBizException(DOCUMENT_REJECTED, "操作 Token 超出范围"); }
        if (c.getQuantity() == null || !c.getQuantity().matches("[0-9]{1,16}(\\.[0-9]{1,2})?"))
            throw new CommonBizException(DOCUMENT_REJECTED, "数量须为正数，最多两位小数");
        if (new BigDecimal(c.getQuantity()).signum() <= 0) throw new CommonBizException(DOCUMENT_REJECTED, "数量须大于零");
        if (c.getDocumentLine() == null || c.getDocumentLine().trim().isEmpty() || c.getDocumentLine().length() > 64)
            throw new CommonBizException(DOCUMENT_REJECTED, "请填写 1 至 64 字符的凭据行号");
        c.setDocumentLine(c.getDocumentLine().trim());
        boolean valid = ("RECEIPT".equals(c.getKind()) && c.getFromId() == null && c.getToId() != null
                            && Arrays.asList("PURCHASE","RETURN").contains(c.getSource()))
                || ("ISSUE".equals(c.getKind()) && c.getFromId() != null && c.getToId() == null && "SITE".equals(c.getSource()))
                || ("TRANSFER".equals(c.getKind()) && c.getFromId() != null && c.getToId() != null
                            && !c.getFromId().equals(c.getToId()) && "HANDOVER".equals(c.getSource()));
        if (!valid || c.getSpecId() == null) throw new CommonBizException(DOCUMENT_REJECTED, "类型、库位、规格或业务来源不合法");
    }

    @Transactional(readOnly = true)
    public StockMovement movement(int project, String requestNo) {
        StockMovement row = mapper.visibleMovement(project, RequestContextUtil.getCurrentUserId(), requestNo);
        if (row == null) throw new CommonBizException("流水不存在或无权查看");
        return row;
    }

    @Transactional(readOnly = true)
    public PageResult<StockMovement> movements(int project, Integer stock, String kind, LocalDate start, LocalDate end,
                                                int page, int size) {
        if (size < 1 || size > 100 || page < 1 || (start != null && end != null && start.isAfter(end)))
            throw new CommonBizException(DOCUMENT_REJECTED, "分页或日期范围不合法");
        int actor = RequestContextUtil.getCurrentUserId();
        String first = start == null ? null : start.toString();
        String last = end == null ? null : end.toString();
        return PageResult.buildByResult(mapper.countMovements(project, actor, stock, kind, first, last), page, size,
                mapper.movements(project, actor, stock, kind, first, last, (page - 1L) * size, size));
    }
}
