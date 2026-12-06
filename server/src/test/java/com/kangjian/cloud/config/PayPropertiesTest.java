package com.kangjian.cloud.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 支付渠道启动自检。
 * <p>mock 渠道下 prepay 直接返回成功 = 0 元也能把订单置成已支付,
 * 所以 prod + mock 必须 fail-fast,除非显式打开 allowMockInProd。
 */
class PayPropertiesTest {

    private static PayProperties properties(String profile, String channel, boolean allowMockInProd) {
        PayProperties p = new PayProperties();
        p.setChannel(channel);
        p.setAllowMockInProd(allowMockInProd);
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profile);
        p.setEnvironment(env);
        return p;
    }

    @Test
    void prodWithMock_failsFast() {
        assertThatThrownBy(() -> properties("prod", "mock", false).guardMockChannel())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PAY_ALLOW_MOCK_IN_PROD");
    }

    @Test
    void prodWithMockButExplicitlyAllowed_startups() {
        assertThatCode(() -> properties("prod", "mock", true).guardMockChannel())
                .doesNotThrowAnyException();
    }

    @Test
    void devWithMock_startups() {
        assertThatCode(() -> properties("dev", "mock", false).guardMockChannel())
                .doesNotThrowAnyException();
    }

    @Test
    void prodWithAlipay_startups() {
        assertThatCode(() -> properties("prod", "alipay", false).guardMockChannel())
                .doesNotThrowAnyException();
    }

    @Test
    void blankChannelTreatedAsMock() {
        assertThatThrownBy(() -> properties("prod", "  ", false).guardMockChannel())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void allowMockFlagBindsFromConfiguration() {
        // 确保字段可被 kj.pay.allow-mock-in-prod 绑定(relaxed binding 依赖 setter)
        PayProperties p = new PayProperties();
        assertThat(p.isAllowMockInProd()).isFalse();
        p.setAllowMockInProd(true);
        assertThat(p.isAllowMockInProd()).isTrue();
    }
}
