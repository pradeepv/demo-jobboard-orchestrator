package dev.demo.jobboard.orchestrator.controller;

import dev.demo.jobboard.orchestrator.dto.ErrorResponse;
import dev.demo.jobboard.orchestrator.util.UpstreamException;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.HashMap;
import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {

    private String cid() { return MDC.get("correlationId"); }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, Object> details = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(err -> details.put(err.getField(), err.getDefaultMessage()));
        ErrorResponse body = ErrorResponse.of("VALIDATION_ERROR", "Request validation failed", details, cid());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(UpstreamException.class)
    public ResponseEntity<ErrorResponse> handleUpstream(UpstreamException ex) {
        Map<String, Object> details = new HashMap<>();
        details.put("upstream", ex.getUpstream());
        details.put("status", ex.getStatus());
        details.put("payload", ex.getPayloadExcerpt());
        ErrorResponse body = ErrorResponse.of(ex.getCode() != null ? ex.getCode() : "UPSTREAM_UNAVAILABLE",
                ex.getMessage(), details, cid());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArg(IllegalArgumentException ex) {
        ErrorResponse body = ErrorResponse.of("VALIDATION_ERROR", ex.getMessage(), null, cid());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleGeneric(Exception ex, jakarta.servlet.http.HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/event-stream")) {
            // For SSE, avoid writing JSON to an SSE-negotiated response
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        ErrorResponse body = ErrorResponse.of("INTERNAL_ERROR", "Unexpected error", null, cid());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
