-- One-time import into an empty railway schema. Run in batch mode (stop on error).
USE railway_demo;
SET NAMES utf8mb4;
START TRANSACTION;
SET @demo_password = '$2b$10$Qe1McyoY3WJPCHdTJcybp.2nrHI.VGAP9wqEPaOFniMoCXvyyItzK';
INSERT INTO user (id, phone, nickname, password) VALUES
(501,'13900000501','林舟',@demo_password),(502,'13900000502','宋宁',@demo_password),
(503,'13900000503','许川',@demo_password),(504,'13900000504','周平',@demo_password);
INSERT INTO rail_project VALUES (1,'东线铁路'),(2,'西线铁路');
INSERT INTO rail_section VALUES (1,11,'A 标段'),(1,12,'B 标段'),(2,21,'C 标段');
INSERT INTO rail_project_member (project_id,user_id,active,can_transfer) VALUES
(1,501,1,1),(1,502,1,0),(2,503,1,0),(1,504,1,0),(2,504,1,0);
INSERT INTO rail_section_role VALUES
(1,11,501,'MATERIAL_CLERK',1),(1,12,501,'MATERIAL_CLERK',1),
(1,12,502,'MEMBER',1),(2,21,503,'SAFETY_OFFICER',1),
(1,11,504,'SAFETY_DIRECTOR',1),(1,12,504,'SAFETY_DIRECTOR',1),(1,12,504,'TRAINING_ADMIN',1),
(2,21,504,'SAFETY_OFFICER',1);
INSERT INTO rail_person (id,project_id,section_id,person_no,person_type,name,user_id,position_name,education,speciality,experience_years,certificate,has_credential_file) VALUES
(1001,1,11,'A-M01','MANAGEMENT','林舟',501,'物资经办人','本科','工程管理',6,'安全培训合格',1),
(1004,1,12,'B-M01','MANAGEMENT','周平',504,'项目安全总监','本科','安全工程',9,'安全考核合格',0),
(2001,2,21,'C-M01','MANAGEMENT','许川',503,'安监专务','本科','安全工程',5,'安全考核合格',0);
INSERT INTO rail_person (id,project_id,section_id,person_no,person_type,name,user_id,team,trade_name,special_operation,certificate,entry_date) VALUES
(1002,1,11,'A-L01','LABOUR','陈峰',NULL,'防护一班','架子工','登高架设','演示证 A-01','2026-12-01'),
(1003,1,12,'B-L01','LABOUR','宋宁',502,'线路二班','线路工',NULL,NULL,'2026-12-02');
COMMIT;
