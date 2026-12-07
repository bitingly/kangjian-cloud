-- 修复「套餐 ↔ 检查组」种子:V11 的 JOIN 条件从未命中过任何行
--
-- V11 写的是:
--   JOIN pms_group g ON (p.id = 1 AND g.id IN (4,5)) OR (p.id = 2 AND g.id IN (4,5,6)) …
-- 它假设检查组 id 是 4/5/6。而实际种子(pms_group)只有 3 行:
--   1 GENERAL 一般检查 / 2 BLOOD 血液检查 / 3 IMAGE 影像检查
-- 于是那条 INSERT ... SELECT 一行都选不出来,后缀 DELETE FROM pms_package_group 又把
-- 表清空 —— 结果 pms_package_group 永远是空表。
--
-- 后果是三条用户能直接看到的:
--   1) C 端套餐详情「包含哪些检查」为空;
--   2) 管理端「完成体检」时报告生成直接报「该套餐未配置检查项目」;
--   3) 新加的「体检结果录入」没有可录的项。
--
-- 修法:改成按 group.code 匹配(编码语义稳定,不会随插入顺序变),不再依赖 id。
-- 只在关联表为空时才补:已经有管理端人工配过结构的库不动,避免把别人的配置冲掉。
-- 幂等:重复执行时 @pg_empty 为 0,INSERT 不产生任何行。

SET @pg_empty := (SELECT COUNT(*) = 0 FROM `pms_package_group`);

INSERT INTO `pms_package_group` (`package_id`, `group_id`, `sort`, `create_time`)
SELECT p.id, g.id, g.sort, NOW()
  FROM `pms_package` p
  JOIN `pms_group` g
    ON (p.id = 1 AND g.code IN ('GENERAL', 'BLOOD'))
    OR (p.id = 2 AND g.code IN ('GENERAL', 'BLOOD', 'IMAGE'))
    OR (p.id = 3 AND g.code IN ('BLOOD', 'IMAGE'))
    OR (p.id = 4 AND g.code IN ('BLOOD', 'IMAGE'))
    OR (p.id = 5 AND g.code IN ('GENERAL', 'BLOOD'))
    OR (p.id = 6 AND g.code IN ('GENERAL', 'BLOOD', 'IMAGE'))
 WHERE @pg_empty = 1;
