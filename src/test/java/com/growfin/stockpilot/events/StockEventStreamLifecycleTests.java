package com.growfin.stockpilot.events;

import com.growfin.stockpilot.user.AppUser;
import com.growfin.stockpilot.user.AppUserRepository;
import com.growfin.stockpilot.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class StockEventStreamLifecycleTests {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final StockEventStream stream = spy(new StockEventStream(users));
    private static final StockEvent STOCK_UPDATED = new StockEvent(StockEvent.Type.STOCK_UPDATED, 1L);

    @AfterEach
    void shutDownSender() {
        stream.shutdown();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsMissingOrExpiredExpiry(boolean expired) {
        var token = token(1L, UserRole.ADMIN, expired ? Instant.now().minusSeconds(10) : null);
        assertThatThrownBy(() -> stream.connect(token)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void enforcesBothPerAccountAndGlobalConnectionLimits() {
        for (int connection = 0; connection < 8; connection++) {
            stream.connect(token(1L, UserRole.ADMIN));
        }
        expectConnectionLimit(1L);
        for (long id = 2; id <= 57; id++) {
            stream.connect(token(id, UserRole.ADMIN));
        }
        expectConnectionLimit(58L);
    }

    @Test
    void removesConnectionsReportedBrokenOrTimedOutByServlet() throws Exception {
        SseEmitter broken = newMockEmitter();
        SseEmitter timedOut = newMockEmitter();
        doReturn(broken, timedOut).when(stream).newEmitter(anyLong());
        stream.connect(token(1L, UserRole.ADMIN));
        stream.connect(token(2L, UserRole.ADMIN));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<Throwable>> error = ArgumentCaptor.forClass(Consumer.class);
        verify(broken).onError(error.capture());
        error.getValue().accept(new IOException("broken connection"));

        var timeout = ArgumentCaptor.forClass(Runnable.class);
        verify(timedOut).onTimeout(timeout.capture());
        timeout.getValue().run();

        stream.broadcast(STOCK_UPDATED);
        verify(broken, times(1)).send(any(SseEmitter.SseEventBuilder.class));
        verify(timedOut, times(1)).send(any(SseEmitter.SseEventBuilder.class));
        verify(timedOut).complete();
    }

    @Test
    void heartbeatKeepsAuthorizedClientAndClosesWhenTheAccountCannotBeChecked() throws Exception {
        SseEmitter healthy = newMockEmitter();
        SseEmitter unavailable = newMockEmitter();
        doReturn(healthy, unavailable).when(stream).newEmitter(anyLong());
        AppUser admin = mock(AppUser.class);
        when(admin.isEnabled()).thenReturn(true);
        when(admin.getRole()).thenReturn(UserRole.ADMIN);
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        when(users.findById(2L)).thenThrow(new IllegalStateException("database offline"));
        stream.connect(token(1L, UserRole.ADMIN));
        stream.connect(token(2L, UserRole.ADMIN));

        stream.heartbeat();

        verify(healthy, timeout(2000).times(2)).send(any(SseEmitter.SseEventBuilder.class));
        verify(unavailable, timeout(2000)).complete();
        verify(unavailable, times(1)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restrictedUpdatesCloseConnectionsForDisabledOrDemotedAccounts(boolean enabled) throws Exception {
        SseEmitter emitter = newMockEmitter();
        doReturn(emitter).when(stream).newEmitter(anyLong());
        AppUser changed = mock(AppUser.class);
        when(changed.isEnabled()).thenReturn(enabled);
        if (enabled) {
            when(changed.getRole()).thenReturn(UserRole.STAFF);
        }
        when(users.findById(1L)).thenReturn(Optional.of(changed));
        stream.connect(token(1L, UserRole.ADMIN));
        stream.broadcast(new StockEvent(StockEvent.Type.ALERT_UPDATED, 1L));
        verify(emitter).complete();
        verify(emitter, times(1)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void runtimeSendFailureUnregistersEvenIfCompletionAlsoFails() throws Exception {
        SseEmitter emitter = newMockEmitter();
        doReturn(emitter).when(stream).newEmitter(anyLong());
        doNothing().doThrow(new IllegalStateException("socket closed")).when(emitter)
                .send(any(SseEmitter.SseEventBuilder.class));
        doThrow(new IllegalStateException("already completed")).when(emitter).complete();
        stream.connect(token(1L, UserRole.ADMIN));
        stream.broadcast(STOCK_UPDATED);
        stream.broadcast(STOCK_UPDATED);
        verify(emitter, times(2)).send(any(SseEmitter.SseEventBuilder.class));
        verify(emitter).complete();
    }

    private SseEmitter newMockEmitter() {
        return mock(SseEmitter.class);
    }

    private void expectConnectionLimit(long userId) {
        assertThatThrownBy(() -> stream.connect(token(userId, UserRole.ADMIN)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    private JwtAuthenticationToken token(long id, UserRole role) {
        return token(id, role, Instant.now().plusSeconds(180));
    }

    private JwtAuthenticationToken token(long id, UserRole role, Instant expiry) {
        String subject = Long.toString(id);
        var builder = Jwt.withTokenValue("test-token").header("alg", "HS256").subject(subject).claim("role", role.name());
        if (expiry != null) {
            builder.expiresAt(expiry);
        }
        return new JwtAuthenticationToken(builder.build(), List.of(), subject);
    }
}
