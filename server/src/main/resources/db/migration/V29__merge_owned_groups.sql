-- ============================================================
-- 取消「套餐专属检查组」:把存量专属组归并回公共字典,套餐改为纯引用
-- ============================================================
--
-- 【为什么取消专属组】
-- 专属组(code = PKG{packageId}_G{n})是「写时复制」的产物:套餐编辑页里改一下共享组的
-- 检查项,后端就把整个组复制成该套餐私有的副本。四条后果:
--   1. pms_group / pms_item 一张表同时存「字典」和「套餐私有副本」两种身份,
--      只能靠 code LIKE 'PKG%' 区分 —— 每个查询都要带这个判断,漏一处就是 bug;
--   2. 套餐编辑页必须写 240 行「按 code 增量 diff + 复活逻辑删行 + 三级兜底匹配」,
--      这些复杂度全部只为「不复制」服务;
--   3. 专属组与 pms_package_item_state(V27 的项级例外)表达同一件事,运营该用哪个说不清;
--   4. item_id 会随复制漂移,报告链路被迫在 app_report_item 里存组名/项名快照。
-- 整改后:套餐只能「引用」公共检查组,差异一律由 pms_package_item_state 表达;
--        pms_group / pms_item 成为纯字典,只能由 MIS 字典页维护。
--
-- 【本脚本做什么】
-- 对每个存量专属组,尝试在公共字典里找到「同名的公共组」:
--   找到 → 把该套餐对专属组的引用改为对公共组的引用,专属组与专属项逻辑删除;
--   没找到 / 该套餐已引用同名公共组 → 不动数据,只登记到 pms_group_migrate_report
--          留给人工处理。★ 绝不静默删除任何检查项。
--
-- 【为什么不直接物理删】
-- app_report_item.item_id 指向 pms_item.id,物理删会让历史报告的「录入来源」变成悬空值。
-- 逻辑删除(deleted=1)保持引用完整,同时让它从所有业务查询里消失。
--
-- 【幂等】
-- 全部按「专属组已存在且未删除」为条件驱动,重复执行时第二次已无专属组可处理,零副作用。
-- 诊断表用 CREATE TABLE IF NOT EXISTS + INSERT ... SELECT,不会重复插入(见 §4 的去重条件)。
--
-- 【不影响未迁移的库】
-- 空库(或从未产生过专属组的库)执行本脚本:§1 建表、§2~§4 的 SELECT 全部选中 0 行,
-- 不改任何业务数据。V4 种子的 3 个公共组 / 8 个检查项保持原样。

-- ------------------------------------------------------------
-- §1 迁移诊断表:人工待办清单
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `pms_group_migrate_report` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `package_id`   BIGINT UNSIGNED NOT NULL COMMENT '套餐 id',
  `owned_group_id` BIGINT UNSIGNED NOT NULL COMMENT '专属组 id',
  `owned_code`   VARCHAR(50)     NOT NULL COMMENT '专属组 code(PKG{pkg}_G{n})',
  `owned_name`   VARCHAR(50)     NOT NULL COMMENT '专属组名',
  `item_count`   INT             NOT NULL DEFAULT 0 COMMENT '该专属组下未删除的检查项数',
  `reason`       VARCHAR(200)    NOT NULL COMMENT '未能自动归并的原因(固定文案,便于按类型筛选)',
  -- 以下五列只给 SHARED_PARAM_DIFF 用:参数差异单独存列,不拼进 reason
  -- (拼字符串会遇到字面量与列的 collation 冲突,且会被 VARCHAR(200) 截断)
  `diff_item_name`   VARCHAR(100) DEFAULT NULL COMMENT '参数不一致的检查项名',
  `owned_unit`       VARCHAR(20)  DEFAULT NULL COMMENT '专属副本的单位',
  `shared_unit`      VARCHAR(20)  DEFAULT NULL COMMENT '公共项的单位',
  `owned_ref_range`  VARCHAR(100) DEFAULT NULL COMMENT '专属副本的参考范围',
  `shared_ref_range` VARCHAR(100) DEFAULT NULL COMMENT '公共项的参考范围',
  `handled`      TINYINT         NOT NULL DEFAULT 0 COMMENT '0=待人工处理 1=已处理',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_migrate_owned` (`owned_group_id`),
  KEY `idx_migrate_pkg` (`package_id`),
  KEY `idx_migrate_handled` (`handled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
  COMMENT='专属组归并的人工待办清单;归并成功的不会出现在这里';

-- ------------------------------------------------------------
-- §2 归并:专属组能匹配到同名公共组,且该套餐尚未引用该公共组
-- ------------------------------------------------------------
-- 「匹配」的判据刻意保守 —— 只认组名完全相同:
--   专属组是「用户在套餐页改了共享组内容」的副本,组名通常保持原样;
--   改过名的组无法安全判定它源自哪个公共组,交给人工(进 §3 报告)。
-- 「该套餐尚未引用同名公共组」是硬前提:否则 uk_pkg_group(package_id, group_id)
--   会在改引用时冲突,而一个套餐同时引用「组本身」和「组的副本」正是
--   git 4aa8d82 想修掉的 bug —— 不能在迁移里重新制造它。

-- 2.1 先把要归并的 (套餐, 专属组 → 公共组) 关系定下来,存进临时表。
--     用临时表而不是一条大 UPDATE:后续 §2.2~§2.4 都要用同一份判定结果,
--     重复写三遍 JOIN 条件一旦不一致就会出现「引用改了但组没删」这类半成品。
--
--     ★ 追加一条「项集合必须相同」的硬条件 —— 这是实测发现的坑:
--       真实数据里 PKG10_G1(一般检查)只有「身高体重、血压」两项,而公共组 GENERAL 有
--       「身高、体重、血压」三项(历史专属组把身高体重合成了一项)。直接归并会让套餐
--       从查 2 项变成查 3 项 —— 体检项目凭空变多,客户看到的套餐内容与下单时不一致,
--       已出的报告也对不上。归并必须是「内容等价替换」,不等价就交人工。
--       判据:专属组的项名集合 = 公共组的项名集合(忽略顺序、忽略 unit/ref_range 差异,
--       后者由 §4 登记待办)。
DROP TEMPORARY TABLE IF EXISTS `tmp_owned_merge`;
CREATE TEMPORARY TABLE `tmp_owned_merge` (
  `package_id`     BIGINT UNSIGNED NOT NULL,
  `owned_group_id` BIGINT UNSIGNED NOT NULL,
  `owned_code`     VARCHAR(50)     NOT NULL,
  `shared_group_id` BIGINT UNSIGNED NOT NULL,
  `link_sort`      INT             NOT NULL,
  PRIMARY KEY (`owned_group_id`)
) ENGINE=InnoDB;

INSERT INTO `tmp_owned_merge` (`package_id`, `owned_group_id`, `owned_code`, `shared_group_id`, `link_sort`)
SELECT pg.package_id,
       og.id          AS owned_group_id,
       og.code        AS owned_code,
       sg.id          AS shared_group_id,
       pg.sort        AS link_sort
  FROM `pms_group` og
  JOIN `pms_package_group` pg ON pg.group_id = og.id
  JOIN `pms_group` sg
    ON sg.name = og.name            -- 组名完全相同
   AND sg.deleted = 0
   AND sg.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%'   -- 目标必须是公共字典组
 WHERE og.deleted = 0
   AND og.code COLLATE utf8mb4_general_ci LIKE 'PKG%'       -- 只处理专属组
   -- 该套餐尚未引用这个公共组(否则改引用会撞 uk_pkg_group,且语义上就是重复引用)
   AND NOT EXISTS (
        SELECT 1 FROM `pms_package_group` pg2
         WHERE pg2.package_id = pg.package_id
           AND pg2.group_id   = sg.id
   )
   -- 同名公共组有多个时无法判定该归到哪个,交给人工
   AND (SELECT COUNT(*) FROM `pms_group` s2
         WHERE s2.name = og.name AND s2.deleted = 0
           AND s2.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%') = 1
   -- ★ 项名集合必须完全一致:专属组缺的项、公共组缺的项,数量都要为 0
   AND NOT EXISTS (
        SELECT 1 FROM `pms_item` oi
         WHERE oi.group_id = og.id AND oi.deleted = 0
           AND NOT EXISTS (SELECT 1 FROM `pms_item` si
                            WHERE si.group_id = sg.id AND si.deleted = 0 AND si.name = oi.name)
   )
   AND NOT EXISTS (
        SELECT 1 FROM `pms_item` si
         WHERE si.group_id = sg.id AND si.deleted = 0
           AND NOT EXISTS (SELECT 1 FROM `pms_item` oi
                            WHERE oi.group_id = og.id AND oi.deleted = 0 AND oi.name = si.name)
   );

-- 2.2 改引用:专属组 → 公共组
--     (原「专属组里公共组没有的项 → 转为加项」已删除:§2.1 现在要求两边项名集合完全一致,
--      不一致的根本不会进 tmp_owned_merge,所以那条分支永远选不出行,留着是死代码。
--      项集合不同的情况由 §3 登记为 ITEM_SET_DIFF 交人工。)
UPDATE `pms_package_group` pg
  JOIN `tmp_owned_merge` m ON pg.group_id = m.owned_group_id AND pg.package_id = m.package_id
   SET pg.group_id = m.shared_group_id;

-- 2.3 逻辑删除已归并的专属组 + 其下检查项
--     先项后组:组行留着(报告历史仍能按 group_id 关联到组名),项也只逻辑删。
UPDATE `pms_item` i
  JOIN `tmp_owned_merge` m ON i.group_id = m.owned_group_id
   SET i.deleted = 1
 WHERE i.deleted = 0;

UPDATE `pms_group` g
  JOIN `tmp_owned_merge` m ON g.id = m.owned_group_id
   SET g.deleted = 1
 WHERE g.deleted = 0;

-- ------------------------------------------------------------
-- §3 未能自动归并的专属组 → 登记待办,不动数据
-- ------------------------------------------------------------
-- 三类原因:
--   NO_SHARED_MATCH       字典里没有同名公共组(或同名公共组有多个,无法判定)
--   ALREADY_LINKED_SHARED 该套餐已经引用了同名公共组(改引用会重复)
--   ITEM_SET_DIFF         有唯一同名公共组、也没重复引用,但两边的检查项名集合不同 ——
--                         归并会让套餐多查或少查项目,必须人工确认(实测数据里
--                         「身高体重」被拆成「身高」+「体重」就属于这种)
-- reason 只放类型前缀 + 固定说明,便于按类型筛选;具体差异值在 diff_* 列。
INSERT IGNORE INTO `pms_group_migrate_report`
  (`package_id`, `owned_group_id`, `owned_code`, `owned_name`, `item_count`, `reason`)
SELECT pg.package_id, og.id, og.code, og.name,
       (SELECT COUNT(*) FROM `pms_item` i WHERE i.group_id = og.id AND i.deleted = 0),
       CASE
         WHEN NOT EXISTS (SELECT 1 FROM `pms_group` s
                           WHERE s.name = og.name AND s.deleted = 0
                             AND s.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%')
              OR (SELECT COUNT(*) FROM `pms_group` s2
                    WHERE s2.name = og.name AND s2.deleted = 0
                      AND s2.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%') > 1
         THEN 'NO_SHARED_MATCH:字典里没有唯一的同名公共组,需人工建组或改名后重新归并'
         WHEN EXISTS (SELECT 1 FROM `pms_package_group` pg2
                       JOIN `pms_group` s3 ON s3.id = pg2.group_id
                      WHERE pg2.package_id = pg.package_id
                        AND s3.name = og.name AND s3.deleted = 0
                        AND s3.code COLLATE utf8mb4_general_ci NOT LIKE 'PKG%')
         THEN 'ALREADY_LINKED_SHARED:套餐已引用同名公共组,归并会产生重复引用,需人工决定保留哪份'
         ELSE 'ITEM_SET_DIFF:与同名公共组的检查项不一致,直接归并会让套餐多查或少查项目,需人工确认'
       END
  FROM `pms_group` og
  JOIN `pms_package_group` pg ON pg.group_id = og.id
 WHERE og.deleted = 0
   AND og.code COLLATE utf8mb4_general_ci LIKE 'PKG%'
   -- §2 已归并的(此刻已 deleted=1 或已不在 pms_package_group 里)不会进来
   AND NOT EXISTS (SELECT 1 FROM `tmp_owned_merge` m WHERE m.owned_group_id = og.id);

-- ------------------------------------------------------------
-- §4 参数差异登记:已归并,但专属副本与公共项参数不一致
-- ------------------------------------------------------------
-- 这类差异不能自动处理(见 §2.3),但必须让人看得见,否则运营会以为「迁移没生效」。
--
-- ★ 为什么参数值单独存列、不拼进 reason:
--   MySQL 8 的字符串字面量用连接默认 collation(utf8mb4_0900_ai_ci),而
--   pms_item.unit / ref_range 是 utf8mb4_general_ci —— 同一 CONCAT 里混用会报
--   「Illegal mix of collations for operation 'concat'」。逐段 COLLATE / CONVERT 都
--   压不住(IFNULL 的字面量参数会再次引入冲突),而且把用户数据拼进定长 VARCHAR(200)
--   还会被截断。所以差异值各占一列,reason 只放固定文案。
--   这也是更规范的做法:待办清单要能被 SQL 查询和筛选,而不是只能肉眼看一段话。
INSERT IGNORE INTO `pms_group_migrate_report`
  (`package_id`, `owned_group_id`, `owned_code`, `owned_name`, `item_count`, `reason`,
   `diff_item_name`, `owned_unit`, `shared_unit`, `owned_ref_range`, `shared_ref_range`)
SELECT DISTINCT m.package_id, m.owned_group_id, m.owned_code, og.name, 0,
       'SHARED_PARAM_DIFF',
       oi.name, oi.unit, si.unit, oi.ref_range, si.ref_range
  FROM `tmp_owned_merge` m
  JOIN `pms_group` og ON og.id = m.owned_group_id
  JOIN `pms_item` oi ON oi.group_id = m.owned_group_id
  JOIN `pms_item` si ON si.group_id = m.shared_group_id AND si.name = oi.name
 WHERE oi.deleted = 0 AND si.deleted = 0
   AND (IFNULL(oi.unit, '') <> IFNULL(si.unit, '')
        OR IFNULL(oi.ref_range, '') <> IFNULL(si.ref_range, ''));

DROP TEMPORARY TABLE IF EXISTS `tmp_owned_merge`;

-- ------------------------------------------------------------
-- §5 迁移后自检:这两条查询都应返回 0 行
-- ------------------------------------------------------------
--   ① 还有专属组被套餐引用着(除待人工处理的以外不应再有):
--      SELECT og.code FROM pms_package_group pg
--        JOIN pms_group og ON og.id = pg.group_id
--       WHERE og.code LIKE 'PKG%' AND og.deleted = 0;
--   ② 同一套餐同时引用了「组」与「组的同名副本」(4aa8d82 修过的 bug 不应复现):
--      SELECT pg.package_id FROM pms_package_group pg
--        JOIN pms_group g ON g.id = pg.group_id
--       WHERE g.deleted = 0 GROUP BY pg.package_id, g.name HAVING COUNT(*) > 1;
--
-- 人工待办清单:
--      SELECT * FROM pms_group_migrate_report WHERE handled = 0 ORDER BY package_id;
