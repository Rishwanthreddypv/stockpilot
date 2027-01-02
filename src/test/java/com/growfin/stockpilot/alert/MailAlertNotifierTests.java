package com.growfin.stockpilot.alert;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class MailAlertNotifierTests {

    @Test
    void treatsSmtpAuthenticationFailureAsPermanent() {
        var sender = mock(JavaMailSender.class);
        var failure = new MailAuthenticationException("invalid test credentials");
        doThrow(failure).when(sender).send(any(SimpleMailMessage.class));
        var notifier = new MailAlertNotifier(sender, new AlertSettings("warehouse@example.test", "sender@example.test"));

        assertThatThrownBy(() -> notifier.send(notification()))
                .isInstanceOf(AlertNotifier.PermanentFailure.class).hasCause(failure);
    }

    @Test
    void sendsPlainTextSnapshotToALocalSmtpStub() throws Exception {
        // Use a real SMTP conversation on a random loopback port, without a live email provider.
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setSoTimeout(5000);
            var captured = executor.submit(() -> receiveMessage(server, "250 OK"));
            notifier(server).send(notification());

            assertThat(captured.get(5, TimeUnit.SECONDS)).contains(
                    "RCPT TO:<warehouse@example.test>", "Subject: StockPilot low stock: LAP-01",
                    "Low stock for Laptop (LAP-01)", "Stock at alert: 5", "Reorder level: 10",
                    "Suggested reorder quantity: 30", "Alert time: 2026-12-25T10:30",
                    "Check current inventory before ordering.");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"450 Mailbox temporarily unavailable", "550 No such mailbox"})
    void distinguishesTransientAndInvalidMailboxResponses(String response) throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setSoTimeout(5000);
            var captured = executor.submit(() -> receiveMessage(server, response));
            Class<? extends RuntimeException> expected = response.startsWith("550")
                    ? AlertNotifier.PermanentFailure.class : MailSendException.class;

            assertThatThrownBy(() -> notifier(server).send(notification())).isInstanceOf(expected);
            assertThat(captured.get(5, TimeUnit.SECONDS)).contains("RCPT TO:<warehouse@example.test>");
        }
    }

    private MailAlertNotifier notifier(ServerSocket server) {
        var sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(server.getLocalPort());
        sender.getJavaMailProperties().setProperty("mail.smtp.localhost", "localhost");
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "5000");
        sender.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", "5000");
        return new MailAlertNotifier(sender, new AlertSettings("warehouse@example.test", "stockpilot@example.test"));
    }

    private AlertNotifier.Notification notification() {
        return new AlertNotifier.Notification("warehouse@example.test", "Laptop", "LAP-01",
                5, 10, 30, LocalDateTime.of(2026, 12, 25, 10, 30));
    }

    private List<String> receiveMessage(ServerSocket server, String recipientResponse) throws Exception {
        try (var socket = server.accept();
             var input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
             var output = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII))) {
            socket.setSoTimeout(5000);
            var lines = new ArrayList<String>();
            respond(output, "220 localhost");
            boolean data = false;
            String line;
            while ((line = input.readLine()) != null) {
                lines.add(line);
                if (data) {
                    if (line.equals(".")) {
                        respond(output, "250 Accepted");
                        data = false;
                    }
                } else if (line.startsWith("RCPT TO:")) {
                    respond(output, recipientResponse);
                } else if (line.equals("DATA")) {
                    respond(output, "354 End with a line containing a single dot");
                    data = true;
                } else if (line.equals("QUIT")) {
                    respond(output, "221 Bye");
                    break;
                } else {
                    respond(output, "250 OK");
                }
            }
            return lines;
        }
    }

    private void respond(BufferedWriter output, String line) throws Exception {
        output.write(line + "\r\n");
        output.flush();
    }
}
