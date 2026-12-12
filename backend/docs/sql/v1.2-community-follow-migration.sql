-- Additive migration; preserves existing users, posts and money records.
CREATE TABLE IF NOT EXISTS community_follow (
    follower_id INT NOT NULL,
    followed_id INT NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (follower_id, followed_id),
    KEY idx_followed_follower (followed_id, follower_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Durable cache generation. Publication and generation increment commit together.
CREATE TABLE IF NOT EXISTS community_author_revision (
    user_id INT NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
