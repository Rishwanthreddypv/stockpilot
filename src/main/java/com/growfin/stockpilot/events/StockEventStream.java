package com.growfin.stockpilot.events;

import com.growfin.stockpilot.user.AppUserRepository;
import com.growfin.stockpilot.user.UserRole;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class StockEventStream {

    private static final Logger log = LoggerFactory.getLogger(StockEventStream.class);
    private static final int MAX_CLIENTS = 64;
    private static final int MAX_PER_ACCOUNT = 8;
    private static final Duration MAX_CONNECTION_AGE = Duration.ofMinutes(2);

    private final AppUserRepository users;
    private final List<Client> clients = new ArrayList<>();
    // Network writes run away from request and worker transactions. Bound the backlog as well as connections.
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), task -> new Thread(task, "stockpilot-sse"));

    public StockEventStream(AppUserRepository users) {
        this.users = users;
    }

    SseEmitter connect(JwtAuthenticationToken authentication) {
        Instant now = Instant.now();
        Instant expiry = authentication.getToken().getExpiresAt();
        if (expiry == null || !expiry.isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Access token has expired");
        }
        long timeout = Math.min(MAX_CONNECTION_AGE.toMillis(), Duration.between(now, expiry).toMillis());
        var client = new Client(Long.parseLong(authentication.getName()),
                UserRole.valueOf(authentication.getToken().getClaimAsString("role")), now.plusMillis(timeout),
                newEmitter(Math.max(1, timeout)));
        client.emitter().onCompletion(() -> remove(client));
        client.emitter().onError(error -> remove(client));
        client.emitter().onTimeout(() -> close(client));
        // A comment immediately starts the HTTP response, even when there are no business events.
        send(client, SseEmitter.event().comment("connected"));

        synchronized (clients) {
            long accountConnections = clients.stream().filter(existing -> existing.userId() == client.userId()).count();
            if (clients.size() >= MAX_CLIENTS || accountConnections >= MAX_PER_ACCOUNT) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many live update connections");
            }
            clients.add(client);
        }
        return client.emitter();
    }

    SseEmitter newEmitter(long timeout) {
        return new SseEmitter(timeout);
    }

    // The default phase is AFTER_COMMIT. A rollback never calls this method.
    @TransactionalEventListener
    public void afterCommit(StockEvent event) {
        dispatch(() -> broadcast(event));
    }

    void broadcast(StockEvent event) {
        var data = new StockEvent.Data(event.id(), event.type().eventName(), event.timestamp(), event.status());
        for (Client client : snapshot()) {
            if (!active(client)) {
                continue;
            }
            if (event.type().restricted()) {
                if (client.role() == UserRole.STAFF) {
                    continue;
                }
                // The account may have been changed since the JWT was validated at connection time.
                if (!stillAuthorized(client)) {
                    close(client);
                    continue;
                }
            }
            send(client, SseEmitter.event().name(data.type()).data(data, MediaType.APPLICATION_JSON));
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void heartbeat() {
        dispatch(() -> {
            for (Client client : snapshot()) {
                if (active(client)) {
                    if (stillAuthorized(client)) {
                        send(client, SseEmitter.event().comment("heartbeat"));
                    } else {
                        close(client);
                    }
                }
            }
        });
    }

    private boolean stillAuthorized(Client client) {
        try {
            return users.findById(client.userId())
                    .filter(user -> user.isEnabled() && user.getRole() == client.role()).isPresent();
        } catch (RuntimeException failure) {
            // Fail closed if current account permissions cannot be checked.
            log.warn("Could not validate an active live update connection");
            return false;
        }
    }

    private boolean active(Client client) {
        if (!Instant.now().isBefore(client.deadline())) {
            close(client);
            return false;
        }
        synchronized (clients) {
            return clients.contains(client);
        }
    }

    private void send(Client client, SseEmitter.SseEventBuilder frame) {
        try {
            client.emitter().send(frame);
        } catch (IOException failure) {
            // The servlet container completes broken sockets. Drop our registration immediately.
            remove(client);
        } catch (RuntimeException failure) {
            close(client);
        }
    }

    private void dispatch(Runnable task) {
        if (snapshot().isEmpty()) {
            return;
        }
        try {
            sender.execute(task);
        } catch (RejectedExecutionException failure) {
            log.warn("Live update sender is unavailable or at capacity");
        }
    }

    private List<Client> snapshot() {
        synchronized (clients) {
            return List.copyOf(clients);
        }
    }

    private void remove(Client client) {
        synchronized (clients) {
            clients.remove(client);
        }
    }

    private void close(Client client) {
        remove(client);
        try {
            client.emitter().complete();
        } catch (RuntimeException failure) {
            log.debug("Live update connection was already closed");
        }
    }

    @PreDestroy
    void shutdown() {
        sender.shutdownNow();
        snapshot().forEach(this::close);
    }

    private record Client(long userId, UserRole role, Instant deadline, SseEmitter emitter) {}
}
