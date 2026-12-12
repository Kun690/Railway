USE railway_demo;
SET NAMES utf8mb4;
START TRANSACTION;
INSERT INTO rail_depot VALUES (101,1,11,'A 库'),(102,1,12,'B 库'),(201,2,21,'C 库');
INSERT INTO rail_spec VALUES (1,'防护网 2 m × 6 m','平方米'),(2,'钢丝绳 8 mm','米');
INSERT INTO rail_stock VALUES
(1101,1,101,1,100.00),(1201,1,102,1,20.00),(1202,1,102,2,0.00),(2101,2,201,1,0.00);
INSERT INTO rail_depot_grant VALUES
(1,101,501,1),(1,102,501,1),(1,101,504,0),(1,102,504,0),(2,201,503,0);
INSERT INTO rail_movement
(request_no,project_id,actor_id,actor_name,spec_id,spec_name,unit,to_id,to_name,kind,quantity,source,document_line,business_time)
VALUES
('OPEN-A',1,501,'林舟',1,'防护网 2 m × 6 m','平方米',1101,'A 库','OPENING',100.00,'OPENING','OPEN-A-1','2026-01-01'),
('OPEN-B',1,501,'林舟',1,'防护网 2 m × 6 m','平方米',1201,'B 库','OPENING',20.00,'OPENING','OPEN-B-1','2026-01-01');
COMMIT;
