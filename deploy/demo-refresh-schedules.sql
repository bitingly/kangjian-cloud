-- ============================================================
-- 演示环境号源滚动补齐(幂等,可以反复执行)
--
-- 为什么需要:V4__seed_demo.sql 里的号源是"迁移执行当天往后 7 天",
--   部署一段时间后再打开,未来日期已经没有号源,预约页会变成空白。
-- 这个脚本给所有启用的门店 × 套餐补齐今天起 7 天的号源,已存在的不动,
--   所以既有 booked 数据不会被覆盖。
--
-- 用法(容器里执行):
--   docker compose exec -T mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" kangjian_cloud < deploy/demo-refresh-schedules.sql
-- 也可以挂个每日 cron,长期挂着演示站时自动续号。
-- ============================================================

INSERT INTO pms_schedule (store_id, package_id, exam_date, time_slot, capacity, booked, version, status, create_time, update_time)
SELECT s.id,
       p.id,
       DATE_ADD(CURDATE(), INTERVAL d.n DAY),
       t.slot,
       t.cap,
       0,
       0,
       1,
       NOW(),
       NOW()
FROM (SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
      UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7) d
JOIN pms_store s ON s.status = 1 AND s.deleted = 0
JOIN pms_package p ON p.status = 1 AND p.deleted = 0
JOIN (SELECT '07:30-08:30' AS slot, 10 AS cap
      UNION ALL SELECT '08:30-09:30', 10
      UNION ALL SELECT '09:30-10:30', 8
      UNION ALL SELECT '10:30-11:30', 8) t
WHERE NOT EXISTS (
    SELECT 1 FROM pms_schedule x
    WHERE x.store_id = s.id
      AND x.package_id = p.id
      AND x.exam_date = DATE_ADD(CURDATE(), INTERVAL d.n DAY)
      AND x.time_slot = t.slot
);
