package com.splitwise.mail;

/** Sends one email. Implementations: SMTP (Gmail, Mailpit) or, in local dev, the log. */
public interface EmailSender {

    /**
     * @throws EmailDeliveryException if the message could not be handed to the mail server
     */
    void send(String toAddress, String subject, String textBody, String htmlBody);

    class EmailDeliveryException extends RuntimeException {
        public EmailDeliveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
