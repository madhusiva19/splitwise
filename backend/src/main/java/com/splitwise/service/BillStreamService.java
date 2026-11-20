package com.splitwise.service;

import com.splitwise.dto.BillDtos.BillResponse;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

// Holds the open live-bill connections (one per tab or device watching a bill, in memory only)
// and pushes the bill's full state to all of them whenever it changes. Same approach as the
// notification stream; a restart just means clients reconnect and get a fresh snapshot.
@Service
public class BillStreamService {

    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;

    private final Map<String, List<SseEmitter>> emittersByBill = new ConcurrentHashMap<>();

    // Sends the current state straight away, so a client that connects (or reconnects) after
    // missing an update is immediately up to date.
    public SseEmitter subscribe(String billId, BillResponse snapshot) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emittersByBill.computeIfAbsent(billId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> remove(billId, emitter));
        emitter.onTimeout(() -> remove(billId, emitter));
        emitter.onError(e -> remove(billId, emitter));

        try {
            emitter.send(SseEmitter.event().name("bill").data(snapshot));
        } catch (IOException e) {
            remove(billId, emitter);
        }
        return emitter;
    }

    public void publish(String billId, BillResponse snapshot) {
        List<SseEmitter> emitters = emittersByBill.get(billId);
        if (emitters == null) return;
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("bill").data(snapshot));
            } catch (IOException | IllegalStateException e) {
                emitter.complete();
                remove(billId, emitter);
            }
        }
    }

    @Scheduled(fixedRate = 20_000)
    public void sendHeartbeats() {
        emittersByBill.forEach((billId, emitters) -> {
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                } catch (IOException | IllegalStateException e) {
                    emitter.complete();
                    remove(billId, emitter);
                }
            }
        });
    }

    private void remove(String billId, SseEmitter emitter) {
        List<SseEmitter> emitters = emittersByBill.get(billId);
        if (emitters == null) return;
        emitters.remove(emitter);
        if (emitters.isEmpty()) emittersByBill.remove(billId);
    }
}
