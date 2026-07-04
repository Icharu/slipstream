package com.dataearth.cidashboard.api;

import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.dataearth.cidashboard.metrics.DoraService;
import com.dataearth.cidashboard.sse.SseBroadcaster;
import com.dataearth.cidashboard.state.PipelineState;
import com.dataearth.cidashboard.state.PipelineStateService;

@RestController
@RequestMapping("/api")
public class DashboardApiController {

	private final PipelineStateService stateService;
	private final DoraService doraService;
	private final SseBroadcaster broadcaster;

	public DashboardApiController(PipelineStateService stateService, DoraService doraService,
			SseBroadcaster broadcaster) {
		this.stateService = stateService;
		this.doraService = doraService;
		this.broadcaster = broadcaster;
	}

	@GetMapping("/pipelines")
	public List<PipelineState> pipelines() {
		return stateService.findAll();
	}

	@GetMapping("/metrics/dora")
	public ResponseEntity<?> dora(@RequestParam(defaultValue = "7d") String window) {
		Integer windowDays = switch (window) {
			case "7d" -> 7;
			case "30d" -> 30;
			default -> null;
		};
		if (windowDays == null) {
			return ResponseEntity.badRequest()
					.body(Map.of("error", "window must be 7d or 30d"));
		}
		return ResponseEntity.ok(doraService.compute(windowDays));
	}

	@GetMapping(value = "/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter stream() {
		return broadcaster.subscribe();
	}
}
