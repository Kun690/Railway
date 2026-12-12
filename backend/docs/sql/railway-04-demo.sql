USE railway_demo;
START TRANSACTION;
INSERT INTO community_post(id,project_id,section_id,user_id,title,content,rich_content,activity_id)
VALUES (74001,1,NULL,501,'防护网交接单复核','交接双方在同一张单据行核对规格、面积及两端结存。','交接双方在同一张单据行核对规格、面积及两端结存。',NULL),
       (74002,1,12,502,'B 标段实训出勤核对','报名名册与现场出勤分开记录，培训结束后按档案回查。','报名名册与现场出勤分开记录，培训结束后按档案回查。',301),
       (74003,2,21,503,'西线班前交底','现场人员按岗位核对当日作业安排。','现场人员按岗位核对当日作业安排。',NULL);
INSERT INTO community_author_revision(project_id,user_id,revision) VALUES(1,501,1),(1,502,1),(2,503,1)
    ON DUPLICATE KEY UPDATE revision=revision+1;
COMMIT;
