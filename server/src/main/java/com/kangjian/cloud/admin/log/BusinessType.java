package com.kangjian.cloud.admin.log;

/**
 * 操作类型,与 sys_oper_log.business_type 的取值一一对应。
 *
 * <p>用枚举而不是裸 int:切面写日志时要的是"这次是新增还是删除",
 * 而库里只存 1/2/3。枚举把「语义」和「存储值」绑在一起,前端展示时
 * 再按 code 反查中文,中间不会出现一个 5 谁也不认识。
 */
public enum BusinessType {

    OTHER(0, "其他"),
    CREATE(1, "新增"),
    UPDATE(2, "修改"),
    DELETE(3, "删除"),
    QUERY(4, "查询");

    private final int code;
    private final String label;

    BusinessType(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 库里存的是 tinyint,前端拿到的也是数字;反查中文时不知道的值给"其他"而不是 null */
    public static String labelOf(Integer code) {
        if (code == null) {
            return OTHER.label;
        }
        for (BusinessType t : values()) {
            if (t.code == code) {
                return t.label;
            }
        }
        return OTHER.label;
    }
}
