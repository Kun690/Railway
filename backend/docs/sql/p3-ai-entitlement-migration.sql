-- P3: AI 权益异步发放、幂等领取记录与可并发扣减额度。
CREATE TABLE IF NOT EXISTS ai_benefit_claim (
    id BIGINT NOT NULL,
    event_id VARCHAR(64) NOT NULL,
    activity_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    quota_amount INT NOT NULL,
    claim_status TINYINT NOT NULL DEFAULT 0 COMMENT '0 processing, 1 success, 2 failed',
    request_id VARCHAR(64) NOT NULL,
    occurred_at DATETIME(3) NOT NULL,
    fail_reason VARCHAR(255) DEFAULT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_id (event_id),
    UNIQUE KEY uk_activity_user (activity_id, user_id),
    KEY idx_user_time (user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI权益领取事件';

CREATE TABLE IF NOT EXISTS user_ai_entitlement (
    id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    activity_id BIGINT NOT NULL,
    total_quota INT NOT NULL,
    used_quota INT NOT NULL DEFAULT 0,
    status TINYINT NOT NULL DEFAULT 1 COMMENT '1 valid, 2 exhausted, 3 expired',
    version INT NOT NULL DEFAULT 0,
    expire_time DATETIME DEFAULT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_activity_user (activity_id, user_id),
    KEY idx_user_status_expire (user_id, status, expire_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户AI调用额度';
