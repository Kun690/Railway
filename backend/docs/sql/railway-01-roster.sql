-- MySQL 8, after p0-baseline-schema and p0-foundation in the dedicated schema.
USE railway_demo;

-- A 73-byte legacy AES password occupies 108 Base64 characters before migration.
ALTER TABLE user MODIFY password TEXT NOT NULL;

CREATE TABLE rail_project (
    id INT PRIMARY KEY,
    name VARCHAR(100) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE rail_section (
    project_id INT NOT NULL,
    id INT NOT NULL,
    name VARCHAR(100) NOT NULL,
    PRIMARY KEY (project_id, id),
    FOREIGN KEY (project_id) REFERENCES rail_project(id)
) ENGINE=InnoDB;

CREATE TABLE rail_project_member (
    project_id INT NOT NULL,
    user_id INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    can_transfer BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (project_id, user_id),
    FOREIGN KEY (project_id) REFERENCES rail_project(id),
    FOREIGN KEY (user_id) REFERENCES user(id)
) ENGINE=InnoDB;

CREATE TABLE rail_section_role (
    project_id INT NOT NULL,
    section_id INT NOT NULL,
    user_id INT NOT NULL,
    role_code ENUM('MATERIAL_CLERK','SAFETY_DIRECTOR','SAFETY_OFFICER','TRAINING_ADMIN','MEMBER') NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (project_id, section_id, user_id, role_code),
    KEY ix_role_user (user_id, active, project_id, section_id),
    FOREIGN KEY (project_id, section_id) REFERENCES rail_section(project_id, id),
    FOREIGN KEY (project_id, user_id) REFERENCES rail_project_member(project_id, user_id)
) ENGINE=InnoDB;

CREATE TABLE rail_person (
    id INT PRIMARY KEY AUTO_INCREMENT,
    project_id INT NOT NULL,
    section_id INT NOT NULL,
    person_no VARCHAR(32) NOT NULL,
    person_type ENUM('MANAGEMENT','LABOUR') NOT NULL,
    name VARCHAR(64) NOT NULL,
    user_id INT NULL,
    contact VARCHAR(32),
    position_name VARCHAR(64),
    education VARCHAR(32),
    speciality VARCHAR(64),
    experience_years SMALLINT UNSIGNED,
    team VARCHAR(64),
    trade_name VARCHAR(64),
    special_operation VARCHAR(64),
    certificate VARCHAR(100),
    has_credential_file BOOLEAN NOT NULL DEFAULT FALSE,
    entry_date DATE,
    exit_date DATE,
    UNIQUE (project_id, person_no),
    UNIQUE (project_id, user_id),
    INDEX ix_person_scope (project_id, section_id, id),
    FOREIGN KEY (project_id, section_id) REFERENCES rail_section(project_id, id),
    FOREIGN KEY (project_id, user_id) REFERENCES rail_project_member(project_id, user_id)
) ENGINE=InnoDB;
