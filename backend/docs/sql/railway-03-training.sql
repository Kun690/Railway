-- Apply p1-benefit-activity-migration.sql and p3-ai-entitlement-migration.sql first.
USE railway_demo;
ALTER TABLE ai_benefit_activity MODIFY id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE ai_benefit_claim ADD COLUMN person_id INT NULL,
    ADD UNIQUE KEY uq_class_person(activity_id,person_id),
    ADD FOREIGN KEY (person_id) REFERENCES rail_person(id);

CREATE TABLE rail_activity (
    activity_id BIGINT PRIMARY KEY,
    project_id INT NOT NULL,
    section_id INT NOT NULL,
    kind ENUM('PRACTICAL','DAILY','OFFICE') NOT NULL,
    eligible_role VARCHAR(32) NULL,
    expire_time DATETIME NULL,
    created_by INT NOT NULL,
    FOREIGN KEY(activity_id) REFERENCES ai_benefit_activity(id),
    FOREIGN KEY(project_id,section_id) REFERENCES rail_section(project_id,id),
    FOREIGN KEY(created_by) REFERENCES user(id)
) ENGINE=InnoDB;

CREATE TABLE rail_resource (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id INT NOT NULL,
    section_id INT NOT NULL,
    visibility ENUM('PROJECT','PUBLIC') NOT NULL,
    filename VARCHAR(180) NOT NULL,
    media_type VARCHAR(64) NOT NULL,
    byte_count INT NOT NULL,
    payload MEDIUMBLOB NOT NULL,
    uploaded_by INT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(project_id,section_id) REFERENCES rail_section(project_id,id),
    FOREIGN KEY(uploaded_by) REFERENCES user(id)
) ENGINE=InnoDB;

CREATE TABLE rail_training_attendance (
    activity_id BIGINT NOT NULL,
    person_id INT NOT NULL,
    training_date DATE NOT NULL,
    content VARCHAR(500) NOT NULL,
    grade VARCHAR(48) NOT NULL,
    resource_id INT NULL,
    recorded_by INT NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    PRIMARY KEY(activity_id,person_id),
    FOREIGN KEY(activity_id) REFERENCES rail_activity(activity_id),
    FOREIGN KEY(person_id) REFERENCES rail_person(id),
    FOREIGN KEY(resource_id) REFERENCES rail_resource(id),
    FOREIGN KEY(recorded_by) REFERENCES user(id)
) ENGINE=InnoDB;
