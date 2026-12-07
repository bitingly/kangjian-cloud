-- 报告录入的并发保护:给 app_exam_record 加乐观锁版本号
--
-- 问题(不是理论问题,是能复现的):
--   ReportFillService.save 是「全量覆盖」——先 DELETE 本报告的全部明细,再 INSERT 前端提交的。
--   两位医生(或同一医生开了两个页签)同时录同一份报告时:
--     A: DELETE 旧行 → INSERT 新行 → COMMIT
--     B: DELETE(等 A 的行锁,A 提交后继续,把它刚插的行也删掉) → INSERT 自己的 → COMMIT
--   结果:B 静默覆盖 A,谁都没报错,医生 A 录的几项就这么没了。
--   原先注释里说的「uk_report_item 兜住并发」只在【表里原本没有行】时成立(那时两边都插同一个
--   item_id,唯一键报错);已有数据再录时走的是上面这条覆盖路径,唯一键管不着。
--
-- 做法:乐观锁。明细的 delete/insert 之后更新体检记录时带上 version 条件
--   UPDATE app_exam_record SET ... WHERE id=? AND version=?
--   后者拿到的 version 已经过期 → 影响 0 行 → 抛业务异常 → 整个事务回滚,
--   它删掉的 A 的行随之恢复。用户看到的是「报告已被他人修改,请刷新后重试」,而不是数据没了。
--
-- 为什么不用 SELECT ... FOR UPDATE:那要求把锁加在事务最开头,而 load() 里有一串
--   普通查询,锁的边界和快照的关系容易被后来改代码的人破坏;乐观锁只看一行 version,
--   谁改都能看懂。
--
-- 幂等:列已存在就跳过,与 V9 / V18 / V22 的做法一致。

SET @sql := IF((SELECT COUNT(*) FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_exam_record'
                   AND COLUMN_NAME = 'version') = 0,
  'ALTER TABLE `app_exam_record` ADD COLUMN `version` INT NOT NULL DEFAULT 0 COMMENT ''乐观锁版本号(录入并发保护)'' AFTER `abnormal_count`',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
