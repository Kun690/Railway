-- P0 基础安全与正确性迁移（MySQL 8.0）
-- 执行前请先备份数据库。下面的唯一索引会在存在历史重复数据时主动失败，
-- 以避免迁移脚本静默删除用户数据。

-- 1. 执行前检查：以下查询应当返回 0 行。
select phone, count(*)
from `user`
group by phone
having count(*) > 1;

select zan_user_id, zan_entity_id, zan_entity_type, count(*)
from zan_data
group by zan_user_id, zan_entity_id, zan_entity_type
having count(*) > 1;

select collect_user_id, collect_entity_id, collect_entity_type, count(*)
from collect_data
group by collect_user_id, collect_entity_id, collect_entity_type
having count(*) > 1;

-- 2. 金额改为定点小数。无法转换的历史字符串会在严格模式下使迁移失败。
alter table `user`
    modify column balance decimal(18, 2) not null default 0.00;

alter table trade_record
    modify column amount decimal(18, 2) not null;

alter table trade_board
    modify column amount decimal(18, 2) not null default 0.00;

-- 3. 为历史交易流水生成稳定的请求号，新流水由应用写入 Redis 交易 Token。
alter table trade_record
    add column request_no varchar(64) null after id;

update trade_record
set request_no = concat('legacy-', id)
where request_no is null;

alter table trade_record
    modify column request_no varchar(64) not null,
    add unique key uk_trade_request_no (request_no);

-- 4. 数据库作为用户和社区幂等的最终边界。
alter table `user`
    add unique key uk_user_phone (phone);

alter table zan_data
    add unique key uk_zan_user_entity (zan_user_id, zan_entity_id, zan_entity_type);

alter table collect_data
    add unique key uk_collect_user_entity (collect_user_id, collect_entity_id, collect_entity_type);
