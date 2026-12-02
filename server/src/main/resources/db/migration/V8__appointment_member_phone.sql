-- 预约实名化:门店核验需要体检人手机号
ALTER TABLE app_appointment
    ADD COLUMN member_phone VARCHAR(20) NULL COMMENT '体检人手机号(门店联系用)' AFTER member_id_card_mask;