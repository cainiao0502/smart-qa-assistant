package com.nailinai.ragent.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * LLM 单价配置（每百万 token）。
 *
 * <p>默认全部为 0，表示「未配置单价、成本按 0 计」；部署时按供应商最新价格填写。
 * 不在代码里写死价格，避免价格变动后成本看板给出错误数字。</p>
 */
@Component
@ConfigurationProperties(prefix = "ai.pricing")
public class PricingProperties {

    private String currency = "USD";
    private double defaultInputPer1m = 0.0;
    private double defaultOutputPer1m = 0.0;
    private double defaultCacheReadPer1m = 0.0;

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public double getDefaultInputPer1m() {
        return defaultInputPer1m;
    }

    public void setDefaultInputPer1m(double defaultInputPer1m) {
        this.defaultInputPer1m = defaultInputPer1m;
    }

    public double getDefaultOutputPer1m() {
        return defaultOutputPer1m;
    }

    public void setDefaultOutputPer1m(double defaultOutputPer1m) {
        this.defaultOutputPer1m = defaultOutputPer1m;
    }

    public double getDefaultCacheReadPer1m() {
        return defaultCacheReadPer1m;
    }

    public void setDefaultCacheReadPer1m(double defaultCacheReadPer1m) {
        this.defaultCacheReadPer1m = defaultCacheReadPer1m;
    }
}