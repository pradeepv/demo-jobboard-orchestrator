package dev.demo.jobboard.orchestrator.util;

public class UpstreamException extends RuntimeException {
    private final String code;
    private final String upstream;
    private final Integer status;
    private final String payloadExcerpt;

    public UpstreamException(String code, String message, String upstream, Integer status, String payloadExcerpt, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.upstream = upstream;
        this.status = status;
        this.payloadExcerpt = payloadExcerpt;
    }

    public String getCode() { return code; }
    public String getUpstream() { return upstream; }
    public Integer getStatus() { return status; }
    public String getPayloadExcerpt() { return payloadExcerpt; }
}

