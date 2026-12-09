package com.neobank.neobank.mail;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    private final JavaMailSender mailSender;
    private final OutgoingMailProperties properties;

    public void sendSignupLink(String email, String token) {
        send(email, "Finish signing up to NeoBank", """
                Use this link to choose your name and password and open your NeoBank account:

                %s/signup/complete?token=%s

                If you didn't ask to sign up, you can ignore this email.
                """.formatted(properties.frontendBaseUrl(), token));
    }

    public void sendPasswordResetLink(String email, String token) {
        send(email, "Reset your NeoBank password", """
                Use this link to choose a new password. It works once and only for a short time:

                %s/reset-password?token=%s

                If you didn't ask to reset your password, you can ignore this email; your password stays the same.
                """.formatted(properties.frontendBaseUrl(), token));
    }

    // Answers a signup for an email that is already a customer, so the signup response can't reveal who is one
    public void sendSignupAttempt(String email) {
        send(email, "Someone tried to sign up with your email", """
                Someone just tried to sign up to NeoBank with this email address, which already has an account.

                If it was you, sign in or reset your password: %s/login

                If it wasn't you, you can ignore this email; nothing changed on your account.
                """.formatted(properties.frontendBaseUrl()));
    }

    // Sent after the change is committed, so a mail failure must not fail the request
    public void sendPasswordChanged(String email) {
        try {
            send(email, "Your password was changed", """
                    The password for your NeoBank account was just changed.

                    If this wasn't you, contact us right away.
                    """);
        } catch (MailException e) {
            log.warn("Could not send the password-changed mail", e);
        }
    }

    private void send(String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.from());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        mailSender.send(message);
    }
}
