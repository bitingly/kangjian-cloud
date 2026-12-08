-- ============================================================================
-- V32  存量报告补齐录入清单
--
-- 背景(P0-1):
--   ReportFillService 以前每次都实时查「套餐当前配置」当录入清单,
--   报告内容因此随套餐改动漂移。真实数据里:
--     · 报告 2(RPT20261130001,已审核)有 6 项,套餐现在只剩 5 项,且只有 2 项名字对得上;
--     · 报告 3(RPT20261202001,已审核)有 6 项,套餐现在有 8 项。
--   改成"生成时固化"(ReportGenerateService#freezeItems)之后新报告不再有问题;
--   本迁移处理改造前生成、且【一行明细都没有】的报告 —— 那种报告还没录入过任何结果,
--   它的清单只能按套餐当前配置补,这是唯一可行的选择。
--
-- 【绝不改动已有明细的报告】
--   已经录入过的报告,它的明细行本身就是它当时的清单,也是历史凭据。
--   报告 2 里的「白细胞计数」是当时真查过的项目,按现在的套餐把它删掉等于篡改体检报告。
--   所以 WHERE 条件是「该报告一行明细都没有」,已有行的报告一律不碰。
--
-- 幂等:条件是 NOT EXISTS,重跑不会重复插入。
-- ============================================================================

INSERT INTO app_report_item
    (report_id, item_id, group_name, item_name, unit, ref_range, result_type,
     abnormal_flag, sort)
SELECT r.id,
       i.id,
       g.name,
       i.name,
       i.unit,
       i.ref_range,
       COALESCE(i.result_type, 1),
       0,
       ROW_NUMBER() OVER (PARTITION BY r.id ORDER BY pg.sort, g.id, i.sort, i.id) - 1
  FROM app_report r
  JOIN app_appointment ap ON ap.id = r.appointment_id
  JOIN pms_package_group pg ON pg.package_id = ap.package_id
  JOIN pms_group g ON g.id = pg.group_id AND g.deleted = 0
  JOIN pms_item i ON i.group_id = g.id AND i.deleted = 0
 WHERE NOT EXISTS (SELECT 1 FROM app_report_item ri WHERE ri.report_id = r.id);
