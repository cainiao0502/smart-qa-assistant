package com.nailinai.ragent.infra.chat;

/**
 * 请求超出模型上下文窗口。
 *
 * <p>语义上这不是供应商故障：换一个候选供应商同样会超长，重试也不会成功。
 * 因此 {@code ModelRouter} 必须把它与普通失败区分开——不重试、不切换候选、
 * 不计入熔断统计，否则一次超长请求会把健康供应商误熔断，并拿同一份超长请求
 * 把后续候选全部打一遍。</p>
 *
 * <p>对用户展示的是可操作的提示；技术细节保留在 {@link #detail()} 与 cause 中，
 * 供日志与排查使用。</p>
 */
public class LlmRequestTooLongException extends RuntimeException {

    private final String provider;
    private final int statusCode;
    private final String detail;

    public LlmRequestTooLongException(String provider, int statusCode, String detail, Throwable cause) {
        super("当前问题与上下文超出模型窗口，请缩短问题或减少引用后重试", cause);
        this.provider = provider;
        this.statusCode = statusCode;
        this.detail = detail == null ? "" : detail;
    }

    public String provider() {
        return provider;
    }

    public int statusCode() {
        return statusCode;
    }

    public String detail() {
        return detail;
    }

    @Override
    public String toString() {
        return "LlmRequestTooLongException{provider=" + provider
                + ", status=" + statusCode + ", detail=" + detail + '}';
    }
}