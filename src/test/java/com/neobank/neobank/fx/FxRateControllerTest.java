package com.neobank.neobank.fx;

import com.neobank.neobank.auth.SecurityConfig;
import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(FxRateController.class)
@Import(SecurityConfig.class)
class FxRateControllerTest {

    @MockitoBean
    private FxRateService rateService;

    @MockitoBean
    private PasswordVersionService passwordVersionService;


    @MockitoBean

    private SessionService sessionService;

    @MockitoBean
    private JwtDecoder decoder;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void authenticatedValidBaseReturnsExpectedResponse() throws Exception {
        String email = "example.com";
        FxRateLockResponse response = new FxRateLockResponse(
                "example:2026-08-27T12:00:00Z",
                Instant.parse("2026-08-27T13:00:00Z"),
                CurrencyCode.TRY,
                Map.of(
                        CurrencyCode.TRY, BigDecimal.ONE,
                        CurrencyCode.USD, new BigDecimal("0.02077275"),
                        CurrencyCode.GBP, new BigDecimal("0.01537183"),
                        CurrencyCode.EUR, new BigDecimal("0.01786456")
                )
        );

        given(rateService.createRateLock(CurrencyCode.TRY, email))
                .willReturn(response);

        mockMvc.perform(post("/api/fx/rate-locks")
                        .param("base", CurrencyCode.TRY.name())
                        .with(user(email)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(objectMapper.writeValueAsString(response)));
    }

    @Test
    void missingBaseReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/fx/rate-locks")
                        .with(user("test-user")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(rateService);
    }

    @Test
    void invalidBaseReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/fx/rate-locks")
                        .param("base", CurrencyCode.USD.name().toLowerCase())
                        .with(user("test-user")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(rateService);
    }

    @Test
    void unauthenticatedRequestReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/fx/rate-locks")
                        .param("base", CurrencyCode.USD.name()).with(csrf()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(rateService);
    }

}
