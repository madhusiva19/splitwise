package com.splitwise.mail;

import com.splitwise.service.AuthService.PendingVerification;
import com.splitwise.service.EmailVerificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Emails sign-up and password-reset codes, and the "password changed" notice. Called by the controller after the sign-up transaction has committed,
 * so a slow or failing mail server never holds a database transaction open or undoes the
 * sign-up; the user can press "Resend code" instead.
 */
@Component
public class VerificationMailer {

    private static final Logger log = LoggerFactory.getLogger(VerificationMailer.class);

    private final EmailSender emailSender;
    private final EmailVerificationService verification;
    private final String appName;

    public VerificationMailer(EmailSender emailSender, EmailVerificationService verification,
                              @Value("${app.mail.from-name:Splitwise}") String appName) {
        this.emailSender = emailSender;
        this.verification = verification;
        this.appName = appName;
    }

    /** Sign-up code. @return true if the mail server accepted the message */
    public boolean send(PendingVerification pending) {
        return deliver(pending.email(),
                VerificationEmail.build(appName, pending.name(), pending.code(), verification.ttlMinutes()));
    }

    /** Password reset code. @return true if the mail server accepted the message */
    public boolean sendPasswordReset(PendingVerification pending) {
        return deliver(pending.email(),
                VerificationEmail.buildPasswordReset(appName, pending.name(), pending.code(), verification.ttlMinutes()));
    }

    /** Tells the owner their password was reset. Best effort: a failure is only logged. */
    public void sendPasswordChanged(String email, String name) {
        deliver(email, VerificationEmail.buildPasswordChanged(appName, name));
    }

    private boolean deliver(String to, VerificationEmail.Content content) {
        try {
            emailSender.send(to, content.subject(), content.text(), content.html());
            return true;
        } catch (EmailSender.EmailDeliveryException e) {
            log.error("Email \"{}\" to {} failed", content.subject().replaceAll("\\d{6}", "******"), to, e);
            return false;
        }
    }
}
