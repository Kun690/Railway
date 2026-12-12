-- Apply original p4-hot-post-event, v1.2-community-follow and v1.3-community-view first.
USE railway_demo;

ALTER TABLE community_post
    ADD project_id INT NULL,
    ADD section_id INT NULL,
    ADD resource_id INT NULL,
    ADD activity_id BIGINT NULL,
    ADD visible BOOLEAN NOT NULL DEFAULT TRUE,
    ADD FOREIGN KEY (project_id) REFERENCES rail_project(id),
    ADD FOREIGN KEY (project_id, section_id) REFERENCES rail_section(project_id,id),
    ADD FOREIGN KEY (resource_id) REFERENCES rail_resource(id),
    ADD FOREIGN KEY (activity_id) REFERENCES rail_activity(activity_id),
    ADD INDEX ix_case_list(project_id,visible,id),
    ADD INDEX ix_case_author(project_id,user_id,create_time,id);

-- Existing unassigned relations stay in reserved namespace 0, outside railway projects.
ALTER TABLE community_follow ADD project_id INT NOT NULL DEFAULT 0, DROP PRIMARY KEY,
    ADD PRIMARY KEY(project_id,follower_id,followed_id),
    ADD INDEX ix_follow_project_reverse(project_id,followed_id,follower_id);
ALTER TABLE community_author_revision ADD project_id INT NOT NULL DEFAULT 0, DROP PRIMARY KEY,
    ADD PRIMARY KEY(project_id,user_id);
