-- Palm Bank legacy baseline schema (before P0 hardening).
-- Use this script only for a new, empty database. Existing installations should
-- start with p0-foundation-migration.sql so their data is preserved.

CREATE TABLE IF NOT EXISTS `user` (
    id INT NOT NULL AUTO_INCREMENT,
    nickname VARCHAR(64) DEFAULT NULL,
    school_name VARCHAR(128) DEFAULT NULL,
    gender TINYINT DEFAULT NULL,
    phone VARCHAR(32) NOT NULL,
    email VARCHAR(128) DEFAULT NULL,
    logo VARCHAR(255) DEFAULT NULL,
    password VARCHAR(100) NOT NULL,
    card_id VARCHAR(64) DEFAULT NULL,
    balance VARCHAR(32) NOT NULL DEFAULT '0.00',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_user_card_delete (card_id, is_delete),
    KEY idx_user_delete (is_delete)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS user_token (
    id INT NOT NULL AUTO_INCREMENT,
    user_id INT NOT NULL,
    token VARCHAR(96) NOT NULL,
    platform TINYINT NOT NULL,
    expire_time DATETIME NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_token_token (token),
    KEY idx_user_token_user_platform (user_id, platform, is_delete)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS trade_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    trade_channel INT NOT NULL,
    trade_type INT NOT NULL,
    pay_user_id INT DEFAULT NULL,
    payee_user_id INT DEFAULT NULL,
    amount VARCHAR(32) NOT NULL,
    pay_account VARCHAR(64) DEFAULT NULL,
    payee_account VARCHAR(64) DEFAULT NULL,
    remark VARCHAR(255) DEFAULT NULL,
    trade_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_trade_pay_user_time (pay_user_id, is_delete, trade_time),
    KEY idx_trade_payee_user_time (payee_user_id, is_delete, trade_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS trade_board (
    id INT NOT NULL AUTO_INCREMENT,
    amount VARCHAR(32) NOT NULL DEFAULT '0.00',
    user_trade_type TINYINT NOT NULL,
    date_type TINYINT NOT NULL,
    date_position INT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    user_id INT NOT NULL,
    trade_channel_name VARCHAR(64) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_trade_board_user_type (user_id, user_trade_type, date_type, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS community_post (
    id BIGINT NOT NULL,
    title VARCHAR(255) NOT NULL,
    content TEXT NULL,
    rich_content LONGTEXT NULL,
    user_id INT NOT NULL,
    zan_cnt INT NOT NULL DEFAULT 0,
    collect_cnt INT NOT NULL DEFAULT 0,
    view_cnt INT NOT NULL DEFAULT 0,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_community_post_user_time (user_id, create_time),
    KEY idx_community_post_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS zan_data (
    id INT NOT NULL AUTO_INCREMENT,
    zan_user_id INT NOT NULL,
    zan_entity_id BIGINT NOT NULL,
    zan_entity_type INT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_zan_entity_time (zan_entity_type, zan_entity_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS collect_data (
    id INT NOT NULL AUTO_INCREMENT,
    collect_user_id INT NOT NULL,
    collect_entity_id BIGINT NOT NULL,
    collect_entity_type INT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_collect_user_time (collect_user_id, create_time),
    KEY idx_collect_entity_time (collect_entity_type, collect_entity_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS comment (
    id INT NOT NULL AUTO_INCREMENT,
    comment_user_id INT NOT NULL,
    comment_entity_id BIGINT NOT NULL,
    comment_entity_type INT NOT NULL,
    comment_content TEXT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_comment_entity_time (comment_entity_type, comment_entity_id, create_time),
    KEY idx_comment_user (comment_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS reply (
    id INT NOT NULL AUTO_INCREMENT,
    comment_id INT NOT NULL,
    replier_id INT NOT NULL,
    content TEXT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    is_delete TINYINT NOT NULL DEFAULT 0,
    replied_user_id INT NOT NULL,
    replied_id INT DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_reply_comment_delete (comment_id, is_delete, create_time),
    KEY idx_reply_user (replier_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
