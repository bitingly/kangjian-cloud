package com.kangjian.cloud.report.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 报告明细(app_report_item)。
 * group_name / item_name 是【快照】:检查项目以后改名/调参考范围,历史报告不能变
 */
@Data
@TableName("app_report_item")
public class ReportItemEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long reportId;

    /** 对应 pms_item.id;历史数据(改造前生成的)为空 */
    private Long itemId;

    /** 检查组(血常规/肝功能…) */
    private String groupName;

    /** 检查项(白细胞计数…) */
    private String itemName;

    private String resultValue;

    private String unit;

    private String refRange;

    /** 结果类型快照:1数值 2阴阳性 3文本 4图片。决定异常判定按哪种规则走 */
    private Integer resultType;

    /** 0正常 1偏高 2偏低 3阳性 */
    private Integer abnormalFlag;

    private String doctorAdvice;

    private Integer sort;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}