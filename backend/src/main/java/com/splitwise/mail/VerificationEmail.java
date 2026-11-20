package com.splitwise.mail;

import org.springframework.web.util.HtmlUtils;

/** The account emails (sign-up code, reset code, password changed), as plain text and simple HTML. */
public final class VerificationEmail {

    private VerificationEmail() {}

    public record Content(String subject, String text, String html) {}

    /** Sign-up verification code. */
    public static Content build(String appName, String recipientName, String code, long ttlMinutes) {
        return codeEmail(appName, recipientName, code,
                code + " is your " + appName + " verification code",
                "Your verification code is:",
                "Enter it on the sign-up page to finish creating your account. It expires in "
                        + ttlMinutes + " minutes.",
                "If you didn't sign up, you can ignore this email. Nobody can use the account without this code.");
    }

    /** Password reset code. */
    public static Content buildPasswordReset(String appName, String recipientName, String code, long ttlMinutes) {
        return codeEmail(appName, recipientName, code,
                code + " is your " + appName + " password reset code",
                "Your password reset code is:",
                "Enter it on the reset page, then choose a new password. It expires in "
                        + ttlMinutes + " minutes.",
                "If you didn't ask to reset your password, ignore this email. Your password stays the same.");
    }

    /** Sent after a password reset, so the owner hears about it if it wasn't them. */
    public static Content buildPasswordChanged(String appName, String recipientName) {
        String subject = "Your " + appName + " password was changed";
        String greeting = greeting(recipientName);
        String body = "Your password was just changed, and other devices that were signed in have been signed out.";
        String warning = "If this wasn't you, reset your password again right away using \"Forgot password?\" "
                + "on the sign-in page. Only someone who can read this inbox can do that.";

        String text = greeting + "\n\n" + body + "\n\n" + warning + "\n";
        String html = page(appName, greeting,
                "<p style=\"margin:0 0 16px;font-size:15px\">" + HtmlUtils.htmlEscape(body) + "</p>"
                        + "<p style=\"margin:0;font-size:13px;color:#55594f\">" + HtmlUtils.htmlEscape(warning) + "</p>");
        return new Content(subject, text, html);
    }

    private static Content codeEmail(String appName, String recipientName, String code, String subject,
                                     String lead, String instructions, String footer) {
        String greeting = greeting(recipientName);
        String text = greeting + "\n\n"
                + lead + " " + code + "\n\n"
                + instructions + "\n\n"
                + footer + "\n";
        String html = page(appName, greeting,
                "<p style=\"margin:0 0 8px;font-size:15px\">" + HtmlUtils.htmlEscape(lead) + "</p>"
                        + "<p style=\"margin:0 0 20px;font-size:32px;font-weight:bold;letter-spacing:.3em;"
                        + "font-family:'Courier New',monospace\">" + HtmlUtils.htmlEscape(code) + "</p>"
                        + "<p style=\"margin:0 0 16px;font-size:14px;color:#55594f\">" + HtmlUtils.htmlEscape(instructions) + "</p>"
                        + "<p style=\"margin:0;font-size:12px;color:#8a8d84\">" + HtmlUtils.htmlEscape(footer) + "</p>");
        return new Content(subject, text, html);
    }

    private static String greeting(String recipientName) {
        return recipientName == null || recipientName.isBlank() ? "Hi," : "Hi " + recipientName + ",";
    }

    private static String page(String appName, String greeting, String innerHtml) {
        return """
                <!doctype html>
                <html><body style="margin:0;padding:24px;background:#f6f4ee;font-family:Arial,Helvetica,sans-serif;color:#22261f">
                  <table role="presentation" width="100%%" style="max-width:480px;margin:0 auto;background:#ffffff;border-radius:12px;padding:28px">
                    <tr><td>
                      <p style="margin:0 0 4px;font-size:12px;font-weight:bold;letter-spacing:.08em;color:#2f6f4e">%s</p>
                      <p style="margin:0 0 16px;font-size:15px">%s</p>
                      %s
                    </td></tr>
                  </table>
                </body></html>
                """.formatted(HtmlUtils.htmlEscape(appName.toUpperCase()), HtmlUtils.htmlEscape(greeting), innerHtml);
    }
}
