USE railway_demo;

CREATE TABLE rail_depot (
    id INT PRIMARY KEY,
    project_id INT NOT NULL,
    section_id INT NOT NULL,
    name VARCHAR(64) NOT NULL,
    UNIQUE(project_id,id),
    FOREIGN KEY(project_id,section_id) REFERENCES rail_section(project_id,id)
) ENGINE=InnoDB;

CREATE TABLE rail_depot_grant (
    project_id INT NOT NULL,
    depot_id INT NOT NULL,
    user_id INT NOT NULL,
    can_write BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY(project_id,depot_id,user_id),
    FOREIGN KEY(project_id,depot_id) REFERENCES rail_depot(project_id,id),
    FOREIGN KEY(project_id,user_id) REFERENCES rail_project_member(project_id,user_id)
) ENGINE=InnoDB;

CREATE TABLE rail_spec (
    id INT PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    unit VARCHAR(16) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE rail_stock (
    id INT PRIMARY KEY,
    project_id INT NOT NULL,
    depot_id INT NOT NULL,
    spec_id INT NOT NULL,
    quantity DECIMAL(18,2) NOT NULL,
    UNIQUE(project_id,depot_id,spec_id),
    UNIQUE(project_id,spec_id,id),
    FOREIGN KEY(project_id,depot_id) REFERENCES rail_depot(project_id,id),
    FOREIGN KEY(spec_id) REFERENCES rail_spec(id)
) ENGINE=InnoDB;

CREATE TABLE rail_movement (
    request_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    project_id INT NOT NULL,
    actor_id INT NOT NULL,
    actor_name VARCHAR(64) NOT NULL,
    spec_id INT NOT NULL,
    spec_name VARCHAR(80) NOT NULL,
    unit VARCHAR(16) NOT NULL,
    from_id INT,
    from_name VARCHAR(64),
    to_id INT,
    to_name VARCHAR(64),
    kind ENUM('OPENING','RECEIPT','ISSUE','TRANSFER') NOT NULL,
    quantity DECIMAL(18,2) NOT NULL,
    source VARCHAR(24) NOT NULL,
    document_line VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    business_time DATETIME(3) NOT NULL,
    UNIQUE(project_id,document_line),
    INDEX ix_movement_project_time(project_id,business_time),
    FOREIGN KEY(project_id,actor_id) REFERENCES rail_project_member(project_id,user_id),
    FOREIGN KEY(project_id,spec_id,from_id) REFERENCES rail_stock(project_id,spec_id,id),
    FOREIGN KEY(project_id,spec_id,to_id) REFERENCES rail_stock(project_id,spec_id,id)
) ENGINE=InnoDB;

ALTER TABLE rail_project ADD stock_refreshed_at DATETIME(3);
CREATE TABLE rail_stock_day (
    project_id INT NOT NULL,
    stock_id INT NOT NULL,
    business_day DATE NOT NULL,
    opening DECIMAL(24,2) NOT NULL,
    received DECIMAL(24,2) NOT NULL,
    issued DECIMAL(24,2) NOT NULL,
    transfer_in DECIMAL(24,2) NOT NULL,
    transfer_out DECIMAL(24,2) NOT NULL,
    transfers_in INT NOT NULL,
    transfers_out INT NOT NULL,
    PRIMARY KEY(project_id,stock_id,business_day),
    FOREIGN KEY(stock_id) REFERENCES rail_stock(id)
) ENGINE=InnoDB;
