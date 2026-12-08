package com.kangjian.cloud.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 通用 CRUD 的列表查询参数 —— 前端 crud.js 传的就是这四个(query 参数)。
 *
 * <p>status 必须是 String:前端传的是【中文】(启用 / 停用 / 成功 / 失败 / 进行中 ...),
 * 各 domain 自己翻译成库里的 tinyint。绑成 Integer 会直接 400。
 * page 从 1 开始,size 默认 10 —— 和 el-pagination 的 :page-sizes="[10,20,50]" 对齐。
 */
@Data
@Schema(description = "通用列表查询参数")
public class AdminCrudQuery {

    @Schema(description = "页码,从 1 开始", example = "1")
    private Integer page = 1;

    @Schema(description = "每页条数", example = "10")
    private Integer size = 10;

    @Schema(description = "关键字(各 domain 匹配自己的可搜索列)")
    private String keyword;

    @Schema(description = "状态,中文,如 启用 / 停用", example = "启用")
    private String status;

    @Schema(description = "业务日期 yyyy-MM-dd(预约、排期按 exam_date 过滤)")
    private String date;

    @Schema(description = "门店名称(下拉传中文名,由各 domain 翻译成 store_id)")
    private String storeName;

    /**
     * 所属检查组 id —— 只有 {@code item} 域用它(字典页左侧选组,右侧列该组的项)。
     *
     * <p>通用 CRUD 的查询参数必须保持克制:加一个字段就是给所有 domain 一个可以误用的入口。
     * 所以这条只在 ItemAdminHandler#applyExtraFilter 里被读取,其它域忽略它。
     */
    @Schema(description = "检查组 id(仅 item 域使用:按组过滤检查项)")
    private Long groupId;
}
