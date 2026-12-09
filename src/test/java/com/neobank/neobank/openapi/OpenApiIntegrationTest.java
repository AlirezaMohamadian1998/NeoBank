package com.neobank.neobank.openapi;

import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(MySqlTestContainerConfiguration.class)
class OpenApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiDocsRenderAnonymously() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.paths['/api/auth/token'].post").exists());
    }

    @Test
    void apiDocsAcceptABearerTokenOrTheSessionCookie() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearer.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearer.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.session.in").value("cookie"))
                .andExpect(jsonPath("$.components.securitySchemes.session.name").value("NEOBANK_SESSION"))
                .andExpect(jsonPath("$.security[0].bearer").exists())
                .andExpect(jsonPath("$.security[1].session").exists());
    }

    @Test
    void publicEndpointsNeedNoSignIn() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.responses['401']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/customers/me'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/customers/me'].get.responses['401']").exists());
    }

    @Test
    void sharedErrorsUseTheProblemDetailSchema() throws Exception {
        String deposit = "$.paths['/api/accounts/{accountNumber}/deposits'].post.responses";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.errors").exists())
                .andExpect(jsonPath(deposit + "['400'].content['application/problem+json'].schema.$ref")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath(deposit + "['403']").exists())
                .andExpect(jsonPath(deposit + "['500']").exists())
                .andExpect(jsonPath(deposit + "['503'].headers['Retry-After']").exists());
    }

    @Test
    void tokenRequestsHaveNoCsrfError() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/token'].post.responses['403']").doesNotExist());
    }

    @Test
    void idempotencyKeyIsDocumented() throws Exception {
        String deposit = "$.paths['/api/accounts/{accountNumber}/deposits'].post";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(deposit + ".parameters[?(@.name == 'Idempotency-Key')].schema.pattern")
                        .value("^[a-f0-9]{32}$"))
                .andExpect(jsonPath(deposit + ".parameters[?(@.name == 'Idempotency-Key')].description").isNotEmpty())
                .andExpect(jsonPath(deposit + ".responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/accounts/{accountNumber}/freeze'].post.responses['409']").doesNotExist());
    }

    @Test
    void pageSizeShowsTheMaximum() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans'].get.parameters[?(@.name == 'size')].schema.maximum").value(100));
    }

    @Test
    void endpointsAreGroupedByDomainArea() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans'].get.tags[0]").value("Loans"))
                .andExpect(jsonPath("$.tags[?(@.name == 'Loans')].description").isNotEmpty());
    }

    @Test
    void pagingAndFilterFieldsAreSeparateQueryParameters() throws Exception {
        String history = "$.paths['/api/transactions'].get.parameters";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(history + "[?(@.name == 'page')].in").value("query"))
                .andExpect(jsonPath(history + "[?(@.name == 'accountNumber')].in").value("query"))
                .andExpect(jsonPath(history + "[?(@.name == 'pageable')]").isEmpty())
                .andExpect(jsonPath(history + "[?(@.name == 'filter')]").isEmpty());
    }

    @Test
    void csrfEndpointTakesNoParameters() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/csrf'].get.parameters").doesNotExist());
    }

    @Test
    void swaggerUiIsPublic() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }
}
