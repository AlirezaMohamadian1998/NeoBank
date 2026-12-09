package com.neobank.neobank.shared;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.util.List;

public class MailpitClient {

    private final RestClient restClient;

    public MailpitClient(String baseUrl) {
        restClient = RestClient.create(baseUrl);
    }

    public List<String> subjectsSentTo(String email) {
        JsonNode result = restClient.get()
                .uri("/api/v1/search?query={query}", "to:\"" + email + "\"")
                .retrieve()
                .body(JsonNode.class);

        return result.get("messages").valueStream()
                .map(message -> message.get("Subject").asString())
                .toList();
    }

    // Chaos is global to the container: always pair with restoreDeliveries() in a finally block
    public void rejectDeliveries() {
        setChaos("{\"Recipient\":{\"ErrorCode\":451,\"Probability\":100}}");
    }

    public void restoreDeliveries() {
        setChaos("{}");
    }

    private void setChaos(String triggers) {
        restClient.put()
                .uri("/api/v1/chaos")
                .contentType(MediaType.APPLICATION_JSON)
                .body(triggers)
                .retrieve()
                .toBodilessEntity();
    }
}
