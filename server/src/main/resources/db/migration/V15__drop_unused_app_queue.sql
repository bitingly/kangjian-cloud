-- app_queue(叫号队列)从未被代码引用:签到排队号改由 app_checkin.store_id + checkin_date 生成
-- (见 V13)。队列状态机(等待/叫号中/已体检/过号)属于管理端未实现的功能,先把死表清掉。
DROP TABLE IF EXISTS app_queue;