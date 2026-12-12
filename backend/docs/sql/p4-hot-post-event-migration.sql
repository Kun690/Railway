-- P4 hot-post ranking durable fact stream.
-- Run this migration before deploying code that writes community heat events.
CREATE TABLE IF NOT EXISTS community_post_heat_event (
    id BIGINT NOT NULL COMMENT 'Snowflake event id',
    post_id BIGINT NOT NULL COMMENT 'Community post id',
    event_type TINYINT NOT NULL COMMENT '1=view, 2=like, 3=collect, 4=comment',
    event_delta SMALLINT NOT NULL COMMENT '1=add, -1=cancel/delete',
    occurred_at DATETIME(3) NOT NULL COMMENT 'Business event time',
    PRIMARY KEY (id),
    KEY idx_heat_event_time_post (occurred_at, post_id),
    KEY idx_heat_event_post_time (post_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Community hot-ranking fact events';

-- Historical view timestamps and deleted interactions did not exist before this
-- table, so they cannot be backfilled exactly. Keep the existing Redis ranking
-- keys during the transition. Daily rebuilds become exact after one full day and
-- weekly rebuilds after one full Monday-Sunday window has been recorded.
