package edu.university.erp.common;

/** A rule violation the caller can fix (maps to HTTP 409/400). */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
