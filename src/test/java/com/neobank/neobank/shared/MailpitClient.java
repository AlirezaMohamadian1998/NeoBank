package com.neobank.neobank.shared;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MailpitClient {

    private static final Pattern LINK_TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    private final RestClient restClient;

    public MailpitClient(String baseUrl) {
        restClient = RestClient.create(baseUrl);
    }

    public List<String> subjectsSentTo(String email) {
        return search(email).get("messages").valueStream()
                .map(message -> message.get("Subject").asString())
                .toList();
    }

    public String latestLinkToken(String email) {
        String text = latestText(email);

        Matcher matcher = LINK_TOKEN.matcher(text);
        if (!matcher.find()) {
            throw new AssertionError("The latest mail to " + email + " has no link token");
        }
        return matcher.group(1);
    }

    // Mailpit lists the newest message first
    public String latestText(String email) {
        String id = search(email).get("messages").get(0).get("ID").asString();
        return restClient.get()
                .uri("/api/v1/message/{id}", id)
                .retrieve()
                .body(JsonNode.class)
                .get("Text").asString();
    }

    // Chaos is global to the container: always pair with restoreDeliveries() in a finally block
    public void rejectDeliveries() {
        setChaos("{\"Recipient\":{\"ErrorCode\":451,\"Probability\":100}}");
    }

    public void restoreDeliveries() {
        setChaos("{}");
    }

    private JsonNode search(String email) {
        return restClient.get()
                .uri("/api/v1/search?query={query}", "to:\"" + email + "\"")
                .retrieve()
                .body(JsonNode.class);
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
