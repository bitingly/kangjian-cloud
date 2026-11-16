package com.kangjian.cloud.common.result;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/**
 * 分页结果。它装在 R 的 data 里,不是替代 R。
 * 前端列表页需要两样东西:本页数据(list)+ 总条数(total,用来画分页器)。
 */
@Data
@Schema(description = "分页结果")
public class RPage<T> {

    @Schema(description = "总条数", example = "6")
    private long total;

    @Schema(description = "当前页数据")
    private List<T> list;

    public RPage() {
    }

    public RPage(long total, List<T> list) {
        this.total = total;
        this.list = list;
    }

    public static <T> RPage<T> of(long total, List<T> list) {
        return new RPage<>(total, list);
    }
}