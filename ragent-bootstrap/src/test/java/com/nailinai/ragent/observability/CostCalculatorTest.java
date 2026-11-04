package com.nailinai.ragent.observability;

import com.nailinai.ragent.agent.dto.RunUsage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CostCalculatorTest {

    @Test
    @DisplayName("按 input/output/cache 三类 token 分别计价并扣除缓存部分")
    void estimate_shouldPriceThreeTokenClasses() {
        PricingProperties pricing = new PricingProperties();
        pricing.setDefaultInputPer1m(0.30);
        pricing.setDefaultOutputPer1m(1.20);
        pricing.setDefaultCacheReadPer1m(0.03);
        CostCalculator calculator = new CostCalculator(pricing);

        // 1000 输入中 800 命中缓存；输出 500
        RunUsage usage = new RunUsage(1, 1000, 500, 800, 0, 1234L);
        BigDecimal cost = calculator.estimate(usage);

        // 200*0.30 + 800*0.03 + 500*1.20 = 60 + 24 + 600 = 684 / 1e6 = 0.000684
        assertThat(cost).isEqualByComparingTo(new BigDecimal("0.000684"));
    }

    @Test
    @DisplayName("单价默认 0：成本为 0，不产生误导性数字")
    void estimate_withoutPrices_shouldBeZero() {
        CostCalculator calculator = new CostCalculator(new PricingProperties());

        assertThat(calculator.estimate(new RunUsage(1, 1000, 500, 0, 0, 10L)))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("usage 为 null：成本为 0")
    void estimate_nullUsage_shouldBeZero() {
        assertThat(new CostCalculator(new PricingProperties()).estimate(null))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }
}