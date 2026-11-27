package com.despensa.consumer.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class StreamController {

    private final StreamBroadcaster broadcaster;

    public StreamController(StreamBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    /** Live readings (event "weight"). Only reachable with a valid session. */
    @GetMapping(path = "/api/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return broadcaster.subscribe(session == null ? "" : session.getId());
    }
}
