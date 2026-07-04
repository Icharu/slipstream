package com.dataearth.cidashboard.sse;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.state.PipelineState;

@Component
public class SseBroadcaster {

	private static final Logger log = LoggerFactory.getLogger(SseBroadcaster.class);
	private static final long EMITTER_TIMEOUT_MS = 30L * 60 * 1000;

	private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

	public SseEmitter subscribe() {
		SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
		emitter.onCompletion(() -> emitters.remove(emitter));
		emitter.onTimeout(() -> emitters.remove(emitter));
		emitter.onError(e -> emitters.remove(emitter));
		emitters.add(emitter);
		return emitter;
	}

	public void publish(CiEvent event, PipelineState state) {
		SseEmitter.SseEventBuilder sseEvent = SseEmitter.event()
				.name("pipeline-update")
				.id(event.eventId().toString())
				.data(Map.of("event", event, "state", state), MediaType.APPLICATION_JSON);
		for (SseEmitter emitter : emitters) {
			try {
				emitter.send(sseEvent);
			} catch (IOException | IllegalStateException e) {
				emitters.remove(emitter);
			}
		}
	}

	@Scheduled(fixedDelay = 15_000)
	void heartbeat() {
		for (SseEmitter emitter : emitters) {
			try {
				emitter.send(SseEmitter.event().comment("heartbeat"));
			} catch (IOException | IllegalStateException e) {
				emitters.remove(emitter);
			}
		}
	}

	public int connectedClients() {
		return emitters.size();
	}
}
