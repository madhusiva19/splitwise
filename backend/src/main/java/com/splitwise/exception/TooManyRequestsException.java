package com.splitwise.exception;

/** HTTP 429, e.g. sign-in temporarily locked after repeated wrong passwords. */
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
