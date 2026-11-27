package com.splitwise.mail;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Picks how email goes out. With MAIL_HOST set, real SMTP (Gmail in production, Mailpit in
 * docker-compose). Without it, emails are written to the log, which is only meant for running
 * the backend on your own machine; startup logs a loud warning so it's never missed elsewhere.
 */
@Configuration
public class MailConfig {

    private static final Logger log = LoggerFactory.getLogger(MailConfig.class);

    @Bean
    EmailSender emailSender(@Value("${app.mail.host}") String host,
                            @Value("${app.mail.port}") int port,
                            @Value("${app.mail.username}") String username,
                            @Value("${app.mail.password}") String password,
                            @Value("${app.mail.smtp-auth}") boolean smtpAuth,
                            @Value("${app.mail.starttls}") boolean starttls,
                            @Value("${app.mail.from-address}") String fromAddress,
                            @Value("${app.mail.from-name}") String fromName) {
        if (host == null || host.isBlank()) {
            log.warn("MAIL_HOST is not set: verification emails will be PRINTED TO THE LOG, not sent. "
                    + "Fine for local development only; set MAIL_HOST (e.g. smtp.gmail.com) anywhere else.");
            return (to, subject, text, html) ->
                    log.warn("[email not sent: MAIL_HOST unset] To: {} | Subject: {}\n{}", to, subject, text);
        }

        // Catch the classic Gmail mistakes at startup instead of at the first failed sign-up.
        if (smtpAuth && (username == null || username.isBlank() || password == null || password.isBlank())) {
            log.error("Email: MAIL_SMTP_AUTH is on but MAIL_USERNAME or MAIL_PASSWORD is empty, so every send will fail.");
        } else if (smtpAuth && host.toLowerCase(java.util.Locale.ROOT).contains("gmail") && !username.contains("@")) {
            log.error("Email: MAIL_USERNAME '{}' is not a full email address; Gmail needs e.g. name@gmail.com. "
                    + "Every send will fail until this is fixed.", username);
        }
        if (fromAddress == null || !fromAddress.contains("@")) {
            log.error("Email: the sender address '{}' is not a valid email address (set MAIL_FROM or a full MAIL_USERNAME).",
                    fromAddress);
        }

        JavaMailSenderImpl mailer = new JavaMailSenderImpl();
        mailer.setHost(host.trim());
        mailer.setPort(port);
        if (smtpAuth) {
            mailer.setUsername(username);
            mailer.setPassword(password);
        }
        mailer.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties props = mailer.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", String.valueOf(smtpAuth));
        props.put("mail.smtp.starttls.enable", String.valueOf(starttls));
        props.put("mail.smtp.starttls.required", String.valueOf(starttls));
        // Don't let a slow mail server hang a sign-up request.
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        log.info("Email: sending through {}:{} as {}", host.trim(), port, fromAddress);

        return (to, subject, text, html) -> {
            try {
                MimeMessage message = mailer.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
                helper.setFrom(new InternetAddress(fromAddress, fromName, StandardCharsets.UTF_8.name()));
                helper.setTo(to);
                helper.setSubject(subject);
                helper.setText(text, html);
                mailer.send(message);
            } catch (Exception e) {
                throw new EmailSender.EmailDeliveryException("Could not send email to " + to, e);
            }
        };
    }
}
