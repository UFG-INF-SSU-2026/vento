package com.despensa.consumer.web;

import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import jakarta.annotation.PostConstruct;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.session.SessionDestroyedEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Pushes each new reading to the open Server-Sent Events streams. A stream belongs to a login session
 * and is closed when that session ends (logout or timeout).
 */
@Component
public class StreamBroadcaster {

    private static final int MAX_STREAMS = 20;

    private record Subscriber(SseEmitter emitter, String sessionId) {
    }

    private final WeightStore store;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();

    public StreamBroadcaster(WeightStore store) {
        this.store = store;
    }

    @PostConstruct
    void listen() {
        store.addListener(sample -> send(event(sample)));
    }

    /** Opens a stream that starts with the current reading of each cell. */
    public SseEmitter subscribe(String sessionId) {
        if (subscribers.size() >= MAX_STREAMS) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "too many open streams");
        }
        SseEmitter emitter = new SseEmitter(0L); // no timeout: the session decides how long it lives
        Subscriber subscriber = new Subscriber(emitter, sessionId);
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> subscribers.remove(subscriber));
        emitter.onError(error -> subscribers.remove(subscriber));
        subscribers.add(subscriber);

        // lets a new client show the current weights without waiting for the next window
        for (WeightSample sample : store.latestPerCell()) {
            deliver(subscriber, event(sample));
        }
        return emitter;
    }

    /** Pushes a named event to every open stream (for example "forecast"). Never used for personal data. */
    public void publish(String eventName, Object data) {
        send(SseEmitter.event().name(eventName).data(data));
    }

    @Scheduled(fixedRate = 15_000)
    void keepAlive() {
        send(SseEmitter.event().comment("keep-alive"));
    }

    /** Fired by Spring Security when a session is destroyed by logout or expiry. */
    @EventListener
    void onSessionDestroyed(SessionDestroyedEvent event) {
        for (Subscriber subscriber : subscribers) {
            if (event.getId().equals(subscriber.sessionId())) {
                subscribers.remove(subscriber);
                subscriber.emitter().complete();
            }
        }
    }

    private void send(SseEmitter.SseEventBuilder event) {
        for (Subscriber subscriber : subscribers) deliver(subscriber, event);
    }

    private void deliver(Subscriber subscriber, SseEmitter.SseEventBuilder event) {
        try {
            // an emitter is not safe for concurrent sends (new reading and keep-alive can overlap)
            synchronized (subscriber.emitter()) {
                subscriber.emitter().send(event);
            }
        } catch (IOException | IllegalStateException e) {
            subscribers.remove(subscriber);
        }
    }

    private static SseEmitter.SseEventBuilder event(WeightSample sample) {
        return SseEmitter.event().name("weight").data(CellReading.from(sample));
    }
}
