package com.neobank.neobank.mail;

import com.neobank.neobank.application.ApplicationKind;
import com.neobank.neobank.jobrun.ScheduledJob;
import com.neobank.neobank.loan.collection.CollectionFailureReason;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class MailService {

    private static final String BREVO_SEND_URL = "https://api.brevo.com/v3/smtp/email";

    private static final DateTimeFormatter JOB_RUN_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    private final JavaMailSender mailSender;
    private final OutgoingMailProperties properties;
    private final RestClient brevoRestClient;
    private final String brevoApiKey;

    public MailService(
            JavaMailSender mailSender,
            OutgoingMailProperties properties,
            RestClient.Builder restClientBuilder,
            @Value("${mail.brevo-api-key:}") String brevoApiKey
    ) {
        this.mailSender = mailSender;
        this.properties = properties;
        this.brevoApiKey = brevoApiKey;
        var settings = HttpClientSettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(5))
                .withReadTimeout(Duration.ofSeconds(10));
        this.brevoRestClient = restClientBuilder
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }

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

    public void sendPasswordChanged(String email) {
        send(email, "Your password was changed", """
                The password for your NeoBank account was just changed.

                If this wasn't you, contact us right away.
                """);
    }

    public void sendIncomingTransfer(String email, BigDecimal amount, CurrencyCode currency, String senderFullName, String accountName, String accountLastFour) {
        send(email, "You received %s %s".formatted(amount.toPlainString(), currency), """
                %s sent you %s %s. It's in %s, ending in %s.

                See the details in NeoBank: %s
                """.formatted(senderFullName, amount.toPlainString(), currency, accountName, accountLastFour, properties.frontendBaseUrl()));
    }

    public void sendCollectionFailed(
            String email,
            LocalDate dueDate,
            CollectionFailureReason reason,
            BigDecimal amountNeeded,
            CurrencyCode currency,
            String accountName,
            String accountLastFour
    ) {
        String cause = switch (reason) {
            case INSUFFICIENT_FUNDS -> "%s, ending in %s, didn't have enough money".formatted(accountName, accountLastFour);
            case ACCOUNT_FROZEN -> "%s, ending in %s, is frozen".formatted(accountName, accountLastFour);
        };
        send(email, "We couldn't collect your loan installment", """
                We couldn't collect your loan installment due on %s, because %s.

                To catch up, %s %s is needed now, including any late fees and penalty interest. We'll collect it \
                automatically once that account can pay it. See your loan in NeoBank: %s
                """.formatted(dueDate, cause, amountNeeded.toPlainString(), currency, properties.frontendBaseUrl()));
    }

    public void sendApplicationApproved(String email, ApplicationKind kind, BigDecimal amount, CurrencyCode currency) {
        String money = amount.toPlainString() + " " + currency;
        switch (kind) {
            case LOAN -> send(email, "Your loan application was approved", """
                    We approved your loan of %s and paid it into your account. Its first installment is due in a month.

                    See your loan and its schedule in NeoBank: %s
                    """.formatted(money, properties.frontendBaseUrl()));
            case CREDIT_CARD -> send(email, "Your credit card application was approved", """
                    We approved your %s credit card, with a credit limit of %s.

                    Activate the card in NeoBank to start using it: %s
                    """.formatted(currency, money, properties.frontendBaseUrl()));
            case CREDIT_LIMIT_INCREASE -> send(email, "Your credit limit was raised", """
                    We approved your credit limit increase: your credit card's limit is now %s.

                    See your card in NeoBank: %s
                    """.formatted(money, properties.frontendBaseUrl()));
        }
    }

    public void sendApplicationDeclined(String email, ApplicationKind kind, String reason) {
        String application = switch (kind) {
            case LOAN -> "loan application";
            case CREDIT_CARD -> "credit card application";
            case CREDIT_LIMIT_INCREASE -> "credit limit increase";
        };
        send(email, "Your " + application + " was declined", """
                We couldn't approve your %s.

                Reason: %s

                You can apply again in NeoBank: %s
                """.formatted(application, reason, properties.frontendBaseUrl()));
    }

    // failedItems is null when an error stopped the run. The error itself stays out of the mail: it can hold customer data.
    public void sendJobRunFailed(String email, ScheduledJob job, Instant startedAt, @Nullable Integer failedItems) {
        String jobName = job.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String result = failedItems == null
                ? "was stopped by an error"
                : "finished, but %d of its items failed".formatted(failedItems);
        send(email, "Scheduled job failed: " + jobName, """
                The scheduled job "%s" that started at %s UTC %s.

                See its runs in the admin area, and the server's log for the cause: %s

                If it keeps failing, you won't get another email until it has gone 12 hours without a failed run.
                """.formatted(jobName, JOB_RUN_TIME.format(startedAt), result, properties.frontendBaseUrl()));
    }

    private void send(String to, String subject, String text) {
        if (StringUtils.hasText(brevoApiKey)) {
            sendViaBrevo(to, subject, text);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.from());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        mailSender.send(message);
    }

    private void sendViaBrevo(String to, String subject, String text) {
        Map<String, Object> body = Map.of(
                "sender", Map.of("email", properties.from(), "name", "NeoBank"),
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                "textContent", text
        );
        try {
            brevoRestClient.post()
                    .uri(BREVO_SEND_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("api-key", brevoApiKey)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new MailSendException("Failed to send email via Brevo API", e);
        }
    }
}
