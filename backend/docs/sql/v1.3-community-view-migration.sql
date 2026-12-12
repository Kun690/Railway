-- Additive only. Keep historical view_cnt and heat events unchanged.
-- view_day is derived on the server in Asia/Shanghai, not supplied by clients.
CREATE TABLE IF NOT EXISTS community_post_view (
    post_id BIGINT NOT NULL,
    viewer_id INT NOT NULL,
    view_day DATE NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (post_id, viewer_id, view_day),
    KEY idx_view_day (view_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
