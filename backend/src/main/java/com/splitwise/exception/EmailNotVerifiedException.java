package com.splitwise.exception;

/**
 * Right password, but the sign-up code was never entered. HTTP 403 with
 * {@code "code": "EMAIL_NOT_VERIFIED"} so the frontend can send the user to the code page.
 */
public class EmailNotVerifiedException extends RuntimeException {
    public static final String CODE = "EMAIL_NOT_VERIFIED";

    public EmailNotVerifiedException() {
        super("Please verify your email first. Enter the code we emailed you.");
    }
}
