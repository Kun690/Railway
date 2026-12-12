-- 仅清理 P5 保留 ID 和 token，不触碰其他业务数据。
DELETE FROM user_ai_entitlement WHERE activity_id IN (95000, 95001, 95002);
DELETE FROM ai_benefit_claim WHERE activity_id IN (95000, 95001, 95002);
DELETE FROM ai_benefit_activity WHERE id IN (95000, 95001, 95002);
DELETE FROM user_token WHERE token LIKE 'p5-%';
DELETE FROM `user` WHERE id BETWEEN 96001 AND 97001;
