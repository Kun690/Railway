-- P1 AI 权益活动模型（MySQL 8.0）
-- 执行前请备份数据库；应用启动和活动缓存预热前必须先执行本脚本。

create table if not exists ai_benefit_activity
(
    id              bigint       not null comment '雪花 ID',
    activity_name   varchar(128) not null comment '活动名称',
    status          tinyint      not null comment '0 草稿、1 启用、2 停用',
    total_stock     int          not null comment '总库存',
    available_stock int          not null comment '数据库可用库存，最终核对使用',
    quota_amount    int          not null comment '单份 AI 配额',
    begin_time      datetime     not null comment '开始时间',
    end_time        datetime     not null comment '结束时间',
    version         int          not null default 0 comment '乐观锁版本',
    create_time     datetime     not null default current_timestamp,
    update_time     datetime     not null default current_timestamp on update current_timestamp,
    primary key (id),
    key idx_status_time (status, begin_time, end_time),
    constraint chk_benefit_activity_status check (status in (0, 1, 2)),
    constraint chk_benefit_activity_stock check
        (total_stock >= 0 and available_stock >= 0 and available_stock <= total_stock),
    constraint chk_benefit_activity_quota check (quota_amount >= 0),
    constraint chk_benefit_activity_time check (end_time > begin_time)
) engine = InnoDB
  default charset = utf8mb4
  collate = utf8mb4_unicode_ci
  comment = 'AI 权益活动';
