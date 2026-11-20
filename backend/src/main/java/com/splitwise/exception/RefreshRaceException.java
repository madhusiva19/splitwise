package com.splitwise.exception;

/**
 * A refresh token that was rotated moments ago was presented again, typically by a second tab
 * refreshing at the same time. Still a 401, but the browser already holds the newer cookies
 * (set by the request that won), so the controller must not clear them.
 */
public class RefreshRaceException extends UnauthorizedException {
    public RefreshRaceException(String message) {
        super(message);
    }
}
