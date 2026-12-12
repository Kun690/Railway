USE railway_demo;
START TRANSACTION;
INSERT INTO ai_benefit_activity(id,activity_name,status,total_stock,available_stock,quota_amount,begin_time,end_time)
VALUES (301,'B 标段临边防护实训',1,1,1,1,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 30 DAY),
       (302,'东线办公 AI 次数包',1,10,10,2,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 30 DAY),
       (303,'B 标段日常安全培训',0,0,0,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 30 DAY);
INSERT INTO rail_activity(activity_id,project_id,section_id,kind,eligible_role,expire_time,created_by)
VALUES (301,1,12,'PRACTICAL',NULL,NULL,504),
       (302,1,12,'OFFICE','SAFETY_DIRECTOR',NOW()+INTERVAL 60 DAY,504),
       (303,1,12,'DAILY',NULL,NULL,504);
COMMIT;
