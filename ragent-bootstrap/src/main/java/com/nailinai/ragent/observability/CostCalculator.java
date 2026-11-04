package com.nailinai.ragent.observability;

import com.nailinai.ragent.agent.dto.RunUsage;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 按 {@link PricingProperties} 估算一次 run 的 LLM 成本。
 *
 * <p>当前按「默认单价」计算：多候选路由/多角色模型尚未按 provider/model 分别记账。
 * 这是刻意的阶段性取舍——先把成本字段、落库、展示链路打通，再按模型细分单价。
 * 单价默认 0 时返回 0，不会给出误导性的成本数字。</p>
 */
@Component
public class CostCalculator {

    private static final BigDecimal ONE_MILLION = BigDecimal.valueOf(1_000_000);

    private final PricingProperties pricing;

    public CostCalculator(PricingProperties pricing) {
        this.pricing = pricing;
    }

    public BigDecimal estimate(RunUsage usage) {
        if (usage == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal inputCost = BigDecimal.valueOf(usage.uncachedInputTokens())
                .multiply(BigDecimal.valueOf(pricing.getDefaultInputPer1m()));
        BigDecimal cacheCost = BigDecimal.valueOf(usage.cachedTokens())
                .multiply(BigDecimal.valueOf(pricing.getDefaultCacheReadPer1m()));
        BigDecimal outputCost = BigDecimal.valueOf(usage.outputTokens())
                .multiply(BigDecimal.valueOf(pricing.getDefaultOutputPer1m()));
        return inputCost.add(cacheCost).add(outputCost)
                .divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
    }

    public String currency() {
        return pricing.getCurrency();
    }
}