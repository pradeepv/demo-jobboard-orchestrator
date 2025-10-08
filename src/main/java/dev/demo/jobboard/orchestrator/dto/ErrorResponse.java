package dev.demo.jobboard.orchestrator.dto;

import java.util.Map;

public class ErrorResponse {
    private String code;
    private String message;
    private Map<String, Object> details;
    private String correlationId;
    private String cause;

    public ErrorResponse() {}

    public ErrorResponse(String code, String message, Map<String, Object> details, String correlationId, String cause) {
        this.code = code;
        this.message = message;
        this.details = details;
        this.correlationId = correlationId;
        this.cause = cause;
    }

    public static ErrorResponse of(String code, String message, Map<String, Object> details, String correlationId) {
        return new ErrorResponse(code, message, details, correlationId, null);
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public Map<String, Object> getDetails() { return details; }
    public void setDetails(Map<String, Object> details) { this.details = details; }

    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }

    public String getCause() { return cause; }
    public void setCause(String cause) { this.cause = cause; }
}

