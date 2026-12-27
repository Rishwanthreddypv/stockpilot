package com.growfin.stockpilot.events;

import com.growfin.stockpilot.alert.AlertNotifier;
import com.growfin.stockpilot.item.ItemRequest;
import com.growfin.stockpilot.item.ItemService;
import com.growfin.stockpilot.job.MovementWorker;
import com.growfin.stockpilot.movement.MovementRequest;
import com.growfin.stockpilot.movement.MovementService;
import com.growfin.stockpilot.movement.MovementStatus;
import com.growfin.stockpilot.movement.MovementType;
import com.growfin.stockpilot.user.CreateUserRequest;
import com.growfin.stockpilot.user.UserRole;
import com.growfin.stockpilot.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StockEventStreamTests {

    private static final String STREAM = "/api/events/stream";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserService users;
    @Autowired private ItemService items;
    @Autowired private MovementService movements;
    @Autowired private MovementWorker worker;
    @Autowired private TransactionTemplate transaction;
    @MockitoBean private AlertNotifier notifier;
    @MockitoSpyBean private StockEventStream streams;

    @Test
    void rejectsMissingOrInvalidJwtAndAcceptsValidJwt() throws Exception {
        mvc.perform(get(STREAM)).andExpect(status().isUnauthorized());
        mvc.perform(get(STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer malformed"))
                .andExpect(status().isUnauthorized());
        var stream = connect(login(UserRole.STAFF));
        try {
            assertThat(stream.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
            assertThat(body(stream)).contains(":connected");
        } finally {
            disconnect(stream);
        }
    }

    @Test
    void emitsCommittedWorkerChangesAndKeepsAlertEventsOutOfStaffStream() throws Exception {
        long itemId = createItem("LIVE-" + UUID.randomUUID(), 10L);
        movements.create(new MovementRequest(itemId, MovementType.IN, 20L, null, null, null), "in-" + itemId, "test");
        worker.runCycle();
        var manager = connect(login(UserRole.MANAGER));
        var staff = connect(login(UserRole.STAFF));
        try {
            var movement = movements.create(new MovementRequest(itemId, MovementType.OUT, 15L, null, null, null),
                    "out-" + itemId, "test").movement();
            worker.runCycle();
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                assertThat(body(manager)).contains("event:movement.updated", "event:stock.updated",
                        "event:alert.created", "event:alert.updated", "COMPLETED", "SENT");
                assertThat(body(staff)).contains("event:movement.updated", "event:stock.updated",
                        "\"status\":\"PENDING\"", "\"status\":\"PROCESSING\"", "\"status\":\"COMPLETED\"");
            });
            // Stock and movement state are already visible when the resulting events arrive.
            assertThat(items.get(itemId).onHand()).isEqualTo(5);
            assertThat(movements.get(movement.id()).status()).isEqualTo(MovementStatus.COMPLETED);
            assertThat(body(staff)).doesNotContain("alert.", "QUEUED", "SENT");
            assertThat(body(manager)).doesNotContain("password", "recipient", "createdBy", "balanceAfter");
        } finally {
            disconnect(manager);
            disconnect(staff);
        }
    }

    @Test
    void rollbackSendsNothingAndACommittedChangeIsSeenAfterTheTransaction() throws Exception {
        var stream = connect(login(UserRole.STAFF));
        try {
            long discarded = transaction.execute(status -> {
                long id = createItem("ROLLBACK-" + UUID.randomUUID(), 0L);
                assertThat(body(stream)).doesNotContain("event:stock.updated");
                status.setRollbackOnly();
                return id;
            });
            long saved = transaction.execute(status -> {
                long id = createItem("COMMIT-" + UUID.randomUUID(), 0L);
                assertThat(body(stream)).doesNotContain("event:stock.updated");
                return id;
            });
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(body(stream))
                    .contains("event:stock.updated", "\"id\":" + saved + ",")
                    .doesNotContain("\"id\":" + discarded + ","));
        } finally {
            disconnect(stream);
        }
    }

    @Test
    void completionReleasesAConnectionSlot() throws Exception {
        String token = login(UserRole.STAFF);
        var connections = new java.util.ArrayList<MvcResult>();
        try {
            for (int i = 0; i < 8; i++) {
                connections.add(connect(token));
            }
            mvc.perform(get(STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isTooManyRequests());
            disconnect(connections.removeFirst());
            connections.add(connect(token));
        } finally {
            connections.forEach(this::disconnect);
        }
    }

    @Test
    void disconnectedEmitterCannotFailOrRollBackWorkerCompletion() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        doReturn(emitter).when(streams).newEmitter(anyLong());
        doNothing().doThrow(new IOException("Client disconnected"))
                .when(emitter).send(any(SseEmitter.SseEventBuilder.class));
        long id = createItem("BROKEN-" + UUID.randomUUID(), 0L);
        var movement = movements.create(new MovementRequest(id, MovementType.IN, 3L, null, null, null),
                "broken-" + id, "test").movement();
        var stream = connect(login(UserRole.STAFF));
        try {
            worker.runCycle();
            verify(emitter, timeout(5000).atLeast(2)).send(any(SseEmitter.SseEventBuilder.class));
            assertThat(items.get(id).onHand()).isEqualTo(3);
            assertThat(movements.get(movement.id()).status()).isEqualTo(MovementStatus.COMPLETED);
        } finally {
            disconnect(stream);
        }
    }

    private long createItem(String sku, long threshold) {
        return items.create(new ItemRequest(sku.toUpperCase(java.util.Locale.ROOT), "Stream test", "each", threshold, 1L)).id();
    }

    private String login(UserRole role) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String password = UUID.randomUUID().toString();
        users.create(new CreateUserRequest("Stream viewer", email, password, role));
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private MvcResult connect(String token) throws Exception {
        return mvc.perform(get(STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(request().asyncStarted()).andReturn();
    }

    private void disconnect(MvcResult result) {
        result.getRequest().getAsyncContext().complete();
    }

    private String body(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }
}
