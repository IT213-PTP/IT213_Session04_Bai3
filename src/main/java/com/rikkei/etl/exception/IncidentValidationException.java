package com.rikkei.etl.exception;

/**
 * Ngoại lệ Runtime phục vụ việc Rollback Giao dịch khi dữ liệu AI vi phạm Validation.
 */
public class IncidentValidationException extends RuntimeException {
    public IncidentValidationException(String message) {
        super(message);
    }

    public IncidentValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
