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
            // One readable line with the real reason (e.g. Gmail's "535 Username and Password not
            // accepted"); the full stack trace is only worth its space at debug level.
            log.error("Email \"{}\" to {} failed: {}{}", content.subject().replaceAll("\\d{6}", "******"), to,
                    rootCauseMessage(e), hint(e));
            log.debug("Email failure detail", e);
            return false;
        }
    }

    private static String rootCauseMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return msg.replaceAll("\\s+", " ").trim();
    }

    // The two mistakes that cause nearly every failure when setting up Gmail.
    private static String hint(Throwable e) {
        String all = rootCauseMessage(e).toLowerCase(java.util.Locale.ROOT);
        if (all.contains("535") || all.contains("username and password not accepted") || all.contains("authentication")) {
            return " (check MAIL_USERNAME is the full address, e.g. name@gmail.com, and MAIL_PASSWORD is a 16-character Google app password)";
        }
        if (all.contains("connect") || all.contains("timed out") || all.contains("unknownhost")) {
            return " (check MAIL_HOST and MAIL_PORT, and that the network allows outgoing SMTP)";
        }
        return "";
    }
}
