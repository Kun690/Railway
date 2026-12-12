-- P5 专用压测数据。只使用保留 ID 95000-95002、96001-97001 和 p5-* token。
-- 必须先执行 p1-benefit-activity-migration.sql 与 p3-ai-entitlement-migration.sql。

CREATE TABLE IF NOT EXISTS `user`
(
    id          INT          NOT NULL,
    nickname    VARCHAR(64)  DEFAULT NULL,
    school_name VARCHAR(128) DEFAULT NULL,
    gender      TINYINT      DEFAULT NULL,
    phone       VARCHAR(32)  DEFAULT NULL,
    email       VARCHAR(128) DEFAULT NULL,
    logo        VARCHAR(255) DEFAULT NULL,
    password    VARCHAR(100) NOT NULL,
    card_id     VARCHAR(64)  DEFAULT NULL,
    balance     DECIMAL(18, 2) NOT NULL DEFAULT 0,
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete   TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_phone (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS user_token
(
    id          INT         NOT NULL,
    user_id     INT         NOT NULL,
    token       VARCHAR(96) NOT NULL,
    platform    TINYINT     NOT NULL,
    expire_time DATETIME    NOT NULL,
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete   TINYINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_token_token (token),
    KEY idx_user_token_user_platform (user_id, platform, is_delete)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

DELETE FROM user_ai_entitlement WHERE activity_id IN (95000, 95001, 95002);
DELETE FROM ai_benefit_claim WHERE activity_id IN (95000, 95001, 95002);
DELETE FROM ai_benefit_activity WHERE id IN (95000, 95001, 95002);
DELETE FROM user_token WHERE token LIKE 'p5-%';
DELETE FROM `user` WHERE id BETWEEN 96001 AND 97001;

INSERT INTO `user`
    (id, nickname, phone, password, card_id, balance, is_delete)
WITH RECURSIVE sequence(n) AS
(
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM sequence WHERE n < 1000
)
SELECT 96000 + n,
       CONCAT('P5 User ', n),
       CONCAT('18888', LPAD(n, 6, '0')),
       '$2a$10$P5LoadTestOnlyNotAUsablePasswordHash000000000000000000',
       CONCAT('P5-CARD-', LPAD(n, 6, '0')),
       0,
       0
FROM sequence;

INSERT INTO user_token
    (id, user_id, token, platform, expire_time, is_delete)
WITH RECURSIVE sequence(n) AS
(
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM sequence WHERE n < 1000
)
SELECT 96000 + n,
       96000 + n,
       CONCAT('p5-user-', n),
       1,
       DATE_ADD(NOW(), INTERVAL 1 DAY),
       0
FROM sequence;

INSERT INTO `user`
    (id, nickname, phone, password, card_id, balance, is_delete)
VALUES
    (97001, 'P5 Same User', '18888970001',
     '$2a$10$P5LoadTestOnlyNotAUsablePasswordHash000000000000000000',
     'P5-CARD-97001', 0, 0);

INSERT INTO user_token
    (id, user_id, token, platform, expire_time, is_delete)
VALUES
    (97001, 97001, 'p5-same-user', 1, DATE_ADD(NOW(), INTERVAL 1 DAY), 0);

INSERT INTO ai_benefit_activity
    (id, activity_name, status, total_stock, available_stock, quota_amount,
     begin_time, end_time, version)
VALUES
    (95000, 'P5 cache benchmark', 1, 100000, 100000, 10,
     DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_ADD(NOW(), INTERVAL 1 DAY), 0),
    (95001, 'P5 distinct-user claim', 1, 100, 100, 10,
     DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_ADD(NOW(), INTERVAL 1 DAY), 0),
    (95002, 'P5 same-user claim', 1, 100, 100, 10,
     DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_ADD(NOW(), INTERVAL 1 DAY), 0);
