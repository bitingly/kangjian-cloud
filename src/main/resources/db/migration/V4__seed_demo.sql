-- ============================================================
-- 演示数据 + 两处字段类型修正
-- 说明:原设计把 time_slot 做成 tinyint(第几个时段),
--      但业务上是 "07:30-08:30" 这种字符串,所以先改类型再加数据。
-- ============================================================

ALTER TABLE pms_schedule MODIFY COLUMN time_slot VARCHAR(32) NOT NULL COMMENT '时段,如 07:30-08:30';
ALTER TABLE app_appointment MODIFY COLUMN time_slot VARCHAR(32) NULL COMMENT '时段,如 07:30-08:30';

-- ---------- 1. 未来 7 天 × 3 个套餐 × 4 个时段的号源 ----------
INSERT INTO pms_schedule (store_id, package_id, exam_date, time_slot, capacity, booked, version, status, create_time, update_time)
SELECT 1, p.id, DATE_ADD(CURDATE(), INTERVAL d.n DAY), t.slot, t.cap, t.bk, 0, 1, NOW(), NOW()
FROM (SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7) d
JOIN (SELECT id FROM pms_package WHERE status = 1 AND deleted = 0 ORDER BY id LIMIT 3) p
JOIN (SELECT '07:30-08:30' AS slot, 10 AS cap, 6 AS bk
      UNION ALL SELECT '08:30-09:30', 10, 10
      UNION ALL SELECT '09:30-10:30', 8, 3
      UNION ALL SELECT '10:30-11:30', 8, 8) t;

-- ---------- 2. 优惠券(amount 不能为 null,折扣券给 0) ----------
INSERT INTO mkt_coupon (name, type, threshold, amount, discount, total, received, per_limit, start_time, end_time, status, create_time, update_time)
VALUES ('新人体检立减 50', 1, 299.00, 50.00, NULL, 1000, 0, 1, NOW(), DATE_ADD(NOW(), INTERVAL 90 DAY), 1, NOW(), NOW()),
       ('满 500 减 100',   1, 500.00, 100.00, NULL, 500, 0, 1, NOW(), DATE_ADD(NOW(), INTERVAL 90 DAY), 1, NOW(), NOW()),
       ('满 800 打 9 折',  2, 800.00, 0.00, 0.90, 300, 0, 1, NOW(), DATE_ADD(NOW(), INTERVAL 90 DAY), 1, NOW(), NOW());

-- ---------- 3. 检查组 + 检查项 ----------
INSERT INTO pms_group (name, code, sort, status, create_time, update_time, deleted)
VALUES ('一般检查', 'GENERAL', 1, 1, NOW(), NOW(), 0),
       ('血液检查', 'BLOOD',   2, 1, NOW(), NOW(), 0),
       ('影像检查', 'IMAGE',   3, 1, NOW(), NOW(), 0);

INSERT INTO pms_item (group_id, name, code, unit, ref_range, result_type, price, sort, status, create_time, update_time, deleted)
SELECT g.id, x.name, x.code, x.unit, x.ref_range, 1, x.price, x.sort, 1, NOW(), NOW(), 0
FROM pms_group g
JOIN (SELECT 'GENERAL' AS gcode, '身高' AS name, 'HGT' AS code, 'cm' AS unit, '—' AS ref_range, 5.00 AS price, 1 AS sort
      UNION ALL SELECT 'GENERAL', '体重', 'WGT', 'kg', '—', 5.00, 2
      UNION ALL SELECT 'GENERAL', '血压', 'BP', 'mmHg', '90-140/60-90', 8.00, 3
      UNION ALL SELECT 'BLOOD', '血红蛋白', 'HGB', 'g/L', '115-150', 10.00, 1
      UNION ALL SELECT 'BLOOD', '谷丙转氨酶', 'ALT', 'U/L', '7-40', 12.00, 2
      UNION ALL SELECT 'BLOOD', '空腹血糖', 'GLU', 'mmol/L', '3.9-6.1', 10.00, 3
      UNION ALL SELECT 'IMAGE', '胸部 X 光', 'XRAY', '—', '未见异常', 35.00, 1
      UNION ALL SELECT 'IMAGE', '腹部彩超', 'US', '—', '未见异常', 80.00, 2) x ON x.gcode = g.code;

-- ---------- 4. 一份演示预约(demo 用户 13812345678) ----------
INSERT INTO app_appointment (appt_no, order_id, order_item_id, customer_id, member_name, store_id, package_id, schedule_id, exam_date, time_slot, status, create_time, update_time, deleted)
SELECT 'AP20261101001', 0, 0, c.id, '刘承楷', 1, 1,
       (SELECT id FROM pms_schedule ORDER BY id LIMIT 1),
       DATE_SUB(CURDATE(), INTERVAL 14 DAY), '07:30-08:30', 3, NOW(), NOW(), 0
FROM cus_customer c WHERE c.phone = '13812345678' AND c.deleted = 0 LIMIT 1;

-- ---------- 5. 对应的体检记录 + 已生成报告 ----------
INSERT INTO app_exam_record (appointment_id, member_name, status, abnormal_count, submit_time, audit_time)
SELECT id, member_name, 3, 1, NOW(), NOW() FROM app_appointment WHERE appt_no = 'AP20261101001' LIMIT 1;

INSERT INTO app_report (report_no, exam_record_id, customer_id, appointment_id, status, generated_time, retry_count, create_time, update_time)
SELECT 'RPT20261101001', e.id, a.customer_id, a.id, 1, NOW(), 0, NOW(), NOW()
FROM app_exam_record e
JOIN app_appointment a ON a.id = e.appointment_id
WHERE a.appt_no = 'AP20261101001' LIMIT 1;

INSERT INTO app_report_item (report_id, group_name, item_name, result_value, unit, ref_range, abnormal_flag, doctor_advice, sort, create_time, update_time)
SELECT r.id, x.group_name, x.item_name, x.result_value, x.unit, x.ref_range, x.flag, x.advice, x.sort, NOW(), NOW()
FROM app_report r
JOIN (SELECT '一般检查' AS group_name, '身高' AS item_name, '172' AS result_value, 'cm' AS unit, '—' AS ref_range, 0 AS flag, NULL AS advice, 1 AS sort
      UNION ALL SELECT '一般检查', '体重', '70', 'kg', '—', 0, NULL, 2
      UNION ALL SELECT '一般检查', '血压', '132/86', 'mmHg', '90-140/60-90', 0, NULL, 3
      UNION ALL SELECT '血液检查', '血红蛋白', '142', 'g/L', '115-150', 0, NULL, 4
      UNION ALL SELECT '血液检查', '谷丙转氨酶', '52', 'U/L', '7-40', 1, '轻度偏高,建议复查', 5
      UNION ALL SELECT '影像检查', '胸部 X 光', '未见异常', '—', '未见异常', 0, NULL, 6) x
WHERE r.report_no = 'RPT20261101001';