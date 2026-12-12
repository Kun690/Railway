-- 每个 JMeter 领取场景执行后运行，用于保存一致性核对证据。
SELECT id, total_stock, available_stock
FROM ai_benefit_activity
WHERE id IN (95001, 95002)
ORDER BY id;

SELECT activity_id,
       COUNT(*) AS claim_rows,
       SUM(claim_status = 1) AS successful_claims,
       COUNT(DISTINCT user_id) AS distinct_users,
       COUNT(DISTINCT event_id) AS distinct_events
FROM ai_benefit_claim
WHERE activity_id IN (95001, 95002)
GROUP BY activity_id
ORDER BY activity_id;

SELECT activity_id,
       COUNT(*) AS entitlement_rows,
       COUNT(DISTINCT user_id) AS distinct_users,
       SUM(total_quota) AS granted_quota,
       SUM(used_quota) AS used_quota
FROM user_ai_entitlement
WHERE activity_id IN (95001, 95002)
GROUP BY activity_id
ORDER BY activity_id;

-- 预期：95001 成功领取/权益/用户均为 100，available_stock=0。
-- 预期：95002 成功领取/权益/用户均为 1，available_stock=99。
