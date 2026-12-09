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

    // Sent after the change is committed, so a mail failure must not fail the request
    public void sendPasswordChanged(String email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.from());
        message.setTo(email);
        message.setSubject("Your password was changed");
        message.setText("""
                The password for your NeoBank account was just changed.

                If this wasn't you, contact us right away.
                """);

        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.warn("Could not send the password-changed mail", e);
        }
    }
}
