-- 套餐 ↔ 检查组 关联(让套餐详情能列出"包含哪些检查")幂等写法
DELETE FROM pms_package_group;
INSERT INTO pms_package_group (package_id, group_id, sort, create_time)
SELECT p.id, g.id, g.sort, NOW()
  FROM pms_package p
  JOIN pms_group g
    ON (p.id = 1 AND g.id IN (4,5))
    OR (p.id = 2 AND g.id IN (4,5,6))
    OR (p.id = 3 AND g.id IN (5,6))
    OR (p.id = 4 AND g.id IN (4,6))
    OR (p.id = 5 AND g.id IN (4,5))
    OR (p.id = 6 AND g.id IN (4,5,6))
    OR (p.id = 7 AND g.id IN (5,6));