
package com.growfin.stockpilot.alert;

import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@Profile("prod")
public class HttpMailAlertNotifier implements AlertNotifier {

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final AlertSettings settings;
    private final String endpoint;
    private final String authorization;

    public HttpMailAlertNotifier(
            ObjectMapper mapper,
            AlertSettings settings,
            @Value("${stockpilot.mailpit.url}") String url,
            @Value("${stockpilot.mailpit.username}") String username,
            @Value("${stockpilot.mailpit.password}") String password) {

        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        this.mapper = mapper;
        this.settings = settings;
        this.endpoint =
                url.replaceAll("/+$", "") + "/api/v1/send";

        if (!this.endpoint.startsWith("https://")) {
            throw new IllegalArgumentException(
                    "Mailpit requires an HTTPS URL"
            );
        }

        String credentials = username + ":" + password;

        this.authorization = "Basic "
                + Base64.getEncoder().encodeToString(
                        credentials.getBytes(StandardCharsets.UTF_8)
                );
    }

    @Override
    public void send(Notification notification) {

        String body = """
                Low stock for %s (%s)
                Stock at alert: %d
                Reorder level: %d
                Suggested reorder quantity: %d
                Alert time: %s

                Check current inventory before ordering.
                """.formatted(
                notification.itemName(),
                notification.sku(),
                notification.onHand(),
                notification.reorderLevel(),
                notification.reorderQty(),
                notification.createdAt()
        );

        try {
            Map<String, Object> payload = new HashMap<>();

            // Production uses the configured system sender.
            payload.put(
                    "From",
                    Map.of("Email", settings.from())
            );

            // Send to the enabled ADMIN.
            payload.put(
                    "To",
                    List.of(
                            Map.of("Email", notification.recipient())
                    )
            );

            payload.put(
                    "Subject",
                    "StockPilot low stock: " + notification.sku()
            );

            payload.put("Text", body);

            // Identify the employee who triggered the alert.
            if (notification.initiatorEmail() != null) {
                payload.put(
                        "ReplyTo",
                        List.of(
                                Map.of(
                                        "Email",
                                        notification.initiatorEmail()
                                )
                        )
                );
            }

            String json = mapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Authorization", authorization)
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            int status = response.statusCode();

            if (status >= 200 && status < 300) {
                return;
            }

            if (status >= 400
                    && status < 500
                    && status != 408
                    && status != 429) {

                throw new PermanentFailure(
                        new IllegalStateException(
                                "Mailpit rejected email: HTTP " + status
                        )
                );
            }

            throw new IllegalStateException(
                    "Mailpit delivery failed: HTTP " + status
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Email delivery interrupted", e
            );

        } catch (java.io.IOException e) {

            throw new IllegalStateException(
                    "Mailpit unavailable", e
            );
        }
    }
}
