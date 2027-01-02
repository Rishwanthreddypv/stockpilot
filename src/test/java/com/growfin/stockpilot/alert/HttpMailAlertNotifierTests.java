package com.growfin.stockpilot.alert;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HttpMailAlertNotifierTests {

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = mock(HttpClient.class);
    private final AlertSettings settings = new AlertSettings("recipient@example.test", "sender@example.test");
    private final AlertNotifier.Notification notification = new AlertNotifier.Notification(
            "snapshot@example.test", "Warehouse bin", "BIN-3", 2L, 5L, 10L,
            LocalDateTime.of(2026, 12, 1, 8, 0));

    @Test
    void sendsTheSnapshotOverHttpsWithAnExplicitTimeout() throws Exception {
        status(202);
        notifier().send(notification);

        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        var sent = request.getValue();
        assertThat(sent.method()).isEqualTo("POST");
        assertThat(sent.uri().toString()).isEqualTo("https://mailpit.example.test/api/v1/send");
        assertThat(sent.timeout()).contains(Duration.ofSeconds(15));
        assertThat(sent.headers().firstValue("Content-Type")).contains("application/json");
        assertThat(sent.headers().firstValue("Authorization")).contains("Basic dXNlcjpwYXNz");
        var body = json.readTree(bodyOf(sent));
        assertThat(body.path("From").path("Email").asString()).isEqualTo("sender@example.test");
        assertThat(body.path("To").path(0).path("Email").asString()).isEqualTo("snapshot@example.test");
        assertThat(body.path("Subject").asString()).contains("BIN-3");
        assertThat(body.path("Text").asString()).contains("Warehouse bin", "Stock at alert: 2",
                "Reorder level: 5", "Suggested reorder quantity: 10", "2026-12-01T08:00");
    }

    @Test
    void refusesAnInsecureMailpitUrl() {
        assertThatThrownBy(() -> new HttpMailAlertNotifier(json, settings, "http://mailpit.example.test", "user", "pass"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 499})
    void reportsPermanentClientRejections(int status) throws Exception {
        status(status);
        assertThatThrownBy(() -> notifier().send(notification))
                .isInstanceOf(AlertNotifier.PermanentFailure.class)
                .hasRootCauseMessage("Mailpit rejected email: HTTP " + status);
    }

    @ParameterizedTest
    @ValueSource(ints = {199, 300, 408, 429, 500})
    void leavesOtherFailuresForTheRetryPolicy(int status) throws Exception {
        status(status);
        assertThatThrownBy(() -> notifier().send(notification))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("Mailpit delivery failed: HTTP " + status);
    }

    @Test
    void wrapsTransportFailure() throws Exception {
        var failure = new IOException("test network failure");
        when(http.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenThrow(failure);
        assertThatThrownBy(() -> notifier().send(notification))
                .isInstanceOf(IllegalStateException.class).hasMessage("Mailpit unavailable").hasCause(failure);
    }

    @Test
    void restoresInterruptStatusWhenDeliveryIsInterrupted() throws Exception {
        when(http.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenThrow(new InterruptedException("test interrupt"));
        try {
            assertThatThrownBy(() -> notifier().send(notification))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Email delivery interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            // Preserve the test runner's ability to run the next test.
            Thread.interrupted();
        }
    }

    private HttpMailAlertNotifier notifier() {
        // Mock the client factory only while creating the notifier. The request and classification stay real.
        var builder = mock(HttpClient.Builder.class);
        when(builder.connectTimeout(Duration.ofSeconds(5))).thenReturn(builder);
        when(builder.build()).thenReturn(http);
        try (var factory = mockStatic(HttpClient.class)) {
            factory.when(HttpClient::newBuilder).thenReturn(builder);
            return new HttpMailAlertNotifier(json, settings, "https://mailpit.example.test///", "user", "pass");
        }
    }

    private void status(int code) throws Exception {
        @SuppressWarnings("unchecked")
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(code);
        when(http.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(response);
    }

    private String bodyOf(HttpRequest request) throws Exception {
        var body = HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            public void onSubscribe(Flow.Subscription subscription) { body.onSubscribe(subscription); }
            public void onNext(ByteBuffer buffer) { body.onNext(java.util.List.of(buffer)); }
            public void onError(Throwable error) { body.onError(error); }
            public void onComplete() { body.onComplete(); }
        });
        return body.getBody().toCompletableFuture().get(2, TimeUnit.SECONDS);
    }
}
