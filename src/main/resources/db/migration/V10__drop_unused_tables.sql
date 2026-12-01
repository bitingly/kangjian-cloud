-- 清理 C 端明确不用的表(体检业务没有收货地址、家庭成员已砍、健康档案/营销活动未做)
DROP TABLE IF EXISTS cus_address;
DROP TABLE IF EXISTS cus_family_member;
DROP TABLE IF EXISTS cus_health_profile;
DROP TABLE IF EXISTS mkt_activity;
DROP TABLE IF EXISTS mkt_rule;