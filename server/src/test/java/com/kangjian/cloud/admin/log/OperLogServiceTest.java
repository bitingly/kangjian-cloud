package com.kangjian.cloud.admin.log;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kangjian.cloud.admin.log.mapper.OperLogMapper;
import com.kangjian.cloud.common.result.RPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * 操作日志服务的单元测试。
 *
 * <p>两条底线:
 * 1. 写日志失败必须被吞掉 —— 日志是旁路,不能把正常业务变成 500;
 * 2. 分页参数必须收敛 —— 前端传 size=99999 不能把整张日志表拉进内存。
 */
@ExtendWith(MockitoExtension.class)
class OperLogServiceTest {

    @Mock private OperLogMapper operLogMapper;

    @InjectMocks private OperLogService service;

    @Test
    @DisplayName("写日志成功返回 true")
    void recordSuccess() {
        given(operLogMapper.insert(any(OperLogEntity.class))).willReturn(1);

        boolean ok = service.record(entity());

        assertThat(ok).isTrue();
        verify(operLogMapper).insert(any(OperLogEntity.class));
    }

    @Test
    @DisplayName("数据库不可用时吞掉异常,业务侧看不到报错")
    void recordSwallowsFailure() {
        given(operLogMapper.insert(any(OperLogEntity.class)))
                .willThrow(new DataAccessResourceFailureException("db down"));

        boolean[] result = new boolean[1];
        assertThatCode(() -> result[0] = service.record(entity())).doesNotThrowAnyException();

        assertThat(result[0]).isFalse();
    }

    @Test
    @DisplayName("size 超过 200 被截断,page 不合法回落第 1 页")
    void pageClampsArguments() {
        Page<OperLogEntity> empty = new Page<>(1, 10);
        given(operLogMapper.selectPage(any(), any())).willReturn(empty);

        service.page(0, 99999, null, null);

        ArgumentCaptor<Page<OperLogEntity>> captor = ArgumentCaptor.forClass(Page.class);
        verify(operLogMapper).selectPage(captor.capture(), any());

        assertThat(captor.getValue().getCurrent()).isEqualTo(1);
        assertThat(captor.getValue().getSize()).isEqualTo(200);
    }

    @Test
    @DisplayName("page/size 都为 null 时用默认值 1 / 20")
    void pageDefaults() {
        given(operLogMapper.selectPage(any(), any())).willReturn(new Page<>(1, 20));

        service.page(null, null, null, null);

        ArgumentCaptor<Page<OperLogEntity>> captor = ArgumentCaptor.forClass(Page.class);
        verify(operLogMapper).selectPage(captor.capture(), any());

        assertThat(captor.getValue().getCurrent()).isEqualTo(1);
        assertThat(captor.getValue().getSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("列表把状态码翻译成中文,不把 0/1 直接甩给前端")
    void pageTranslatesLabels() {
        OperLogEntity success = entity();
        success.setStatus(1);
        success.setBusinessType(2);

        OperLogEntity failed = entity();
        failed.setStatus(0);
        failed.setBusinessType(3);

        Page<OperLogEntity> page = new Page<>(1, 20);
        page.setRecords(List.of(success, failed));
        page.setTotal(2);
        given(operLogMapper.selectPage(any(), any())).willReturn(page);

        RPage<OperLogVO> result = service.page(1, 20, null, null);

        assertThat(result.getTotal()).isEqualTo(2);
        assertThat(result.getList().get(0).getStatusText()).isEqualTo("成功");
        assertThat(result.getList().get(0).getBusinessTypeText()).isEqualTo("修改");
        assertThat(result.getList().get(1).getStatusText()).isEqualTo("失败");
        assertThat(result.getList().get(1).getBusinessTypeText()).isEqualTo("删除");
    }

    private static OperLogEntity entity() {
        OperLogEntity e = new OperLogEntity();
        e.setTitle("套餐管理");
        e.setBusinessType(2);
        e.setMethod("AdminCrudController#update");
        e.setRequestUri("/api/admin/package/1");
        e.setOperId(1L);
        e.setOperName("超级管理员");
        e.setStatus(1);
        e.setCostMs(12);
        e.setCreateTime(LocalDateTime.now());
        return e;
    }
}
