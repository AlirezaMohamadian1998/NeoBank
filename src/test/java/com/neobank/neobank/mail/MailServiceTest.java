package com.neobank.neobank.mail;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class MailServiceTest {

    private static final OutgoingMailProperties PROPERTIES =
            new OutgoingMailProperties("no-reply@neobank.test", "https://app.neobank.test", Duration.ofMinutes(1));

    private final JavaMailSender mailSender = mock(JavaMailSender.class);

    private HttpMethod sentMethod;

    private URI sentUri;

    private String sentApiKey;

    private JsonNode sentBody;

    @Test
    void withABrevoKeyTheMailGoesToBrevoAsJsonWithTheKey() {
        MailService mailService = mailServiceAnswering((request, body, execution) -> {
            sentMethod = request.getMethod();
            sentUri = request.getURI();
            sentApiKey = request.getHeaders().getFirst("api-key");
            sentBody = new ObjectMapper().readTree(body);
            return new MockClientHttpResponse(new byte[0], HttpStatus.CREATED);
        });

        mailService.sendPasswordChanged("customer@example.com");

        assertThat(sentMethod).isEqualTo(HttpMethod.POST);
        assertThat(sentUri).hasToString("https://api.brevo.com/v3/smtp/email");
        assertThat(sentApiKey).isEqualTo("brevo-key");
        assertThat(sentBody.at("/sender/email").asString()).isEqualTo("no-reply@neobank.test");
        assertThat(sentBody.at("/sender/name").asString()).isEqualTo("NeoBank");
        assertThat(sentBody.at("/to/0/email").asString()).isEqualTo("customer@example.com");
        assertThat(sentBody.at("/subject").asString()).isEqualTo("Your password was changed");
        assertThat(sentBody.at("/textContent").asString()).contains("password for your NeoBank account was just changed");
        verifyNoInteractions(mailSender);
    }

    @Test
    void aBrevoErrorResponseIsAMailSendException() {
        MailService mailService = mailServiceAnswering((request, body, execution) ->
                new MockClientHttpResponse(new byte[0], HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> mailService.sendPasswordChanged("customer@example.com"))
                .isInstanceOf(MailSendException.class)
                .hasMessage("Failed to send email via Brevo API");
    }

    @Test
    void anUnreachableBrevoIsAMailSendException() {
        MailService mailService = mailServiceAnswering((request, body, execution) -> {
            throw new IOException("Read timed out");
        });

        assertThatThrownBy(() -> mailService.sendPasswordChanged("customer@example.com"))
                .isInstanceOf(MailSendException.class)
                .hasMessage("Failed to send email via Brevo API");
    }

    @Test
    void withoutABrevoKeyTheMailGoesOverSmtp() {
        MailService mailService = new MailService(mailSender, PROPERTIES, RestClient.builder(), "");

        mailService.sendPasswordChanged("customer@example.com");

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    // The interceptor answers in place of Brevo; MailService sets its own request factory, which an interceptor survives
    private MailService mailServiceAnswering(ClientHttpRequestInterceptor brevo) {
        return new MailService(mailSender, PROPERTIES, RestClient.builder().requestInterceptor(brevo), "brevo-key");
    }
}
