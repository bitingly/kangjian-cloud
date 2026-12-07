package com.kangjian.cloud.admin.log.mapper;

import com.kangjian.cloud.admin.log.OperLogEntity;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 操作日志 Mapper。
 * <p>放在 {@code admin.log.mapper} 而不是 {@code admin.log}:项目的
 * {@code @MapperScan("com.kangjian.cloud.**.mapper")} 只扫 {@code *.mapper} 包,
 * 放错位置的表现是"启动时 NoSuchBeanDefinitionException: OperLogMapper",
 * 而不是编译报错 —— 单测全绿、一启动就挂。
 *
 * <p>只有一个分页查询够用,不写 XML:列表条件(标题/操作人/状态)在 Service 里用
 * LambdaQueryWrapper 拼,类型安全,改字段名编译期就能发现。
 */
public interface OperLogMapper extends BaseMapper<OperLogEntity> {
}
