package com.dataearth.cidashboard.webhook;

import static com.dataearth.cidashboard.webhook.Json.stripRefsHeads;
import static com.dataearth.cidashboard.webhook.Json.text;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;
import com.dataearth.cidashboard.event.Provider;
import com.fasterxml.jackson.databind.JsonNode;

@Component
public class GithubPayloadNormalizer {

	public List<CiEvent> normalize(String eventHeader, String deliveryId, JsonNode payload) {
		if (eventHeader == null || payload == null) {
			return List.of();
		}
		return switch (eventHeader) {
			case "push" -> push(deliveryId, payload);
			case "workflow_run" -> workflowRun(deliveryId, payload);
			case "workflow_job" -> workflowJob(deliveryId, payload);
			case "deployment_status" -> deploymentStatus(deliveryId, payload);
			default -> List.of();
		};
	}

	private List<CiEvent> push(String deliveryId, JsonNode payload) {
		String ref = text(payload, "ref");
		if (ref == null || !ref.startsWith("refs/heads/")) {
			return List.of();
		}
		String sha = text(payload, "after");
		if (sha != null && sha.matches("0+")) {
			return List.of();
		}
		return List.of(event(deliveryId, CiEventType.PUSH,
				text(payload, "repository", "full_name"),
				stripRefsHeads(ref),
				sha,
				Json.firstText(payload, new String[] {"pusher", "name"}, new String[] {"sender", "login"}),
				LenientTimestamps.parseOr(text(payload, "head_commit", "timestamp"), Instant.now()),
				null));
	}

	private List<CiEvent> workflowRun(String deliveryId, JsonNode payload) {
		JsonNode run = payload.get("workflow_run");
		if (run == null) {
			return List.of();
		}
		String action = text(payload, "action");
		String repo = text(payload, "repository", "full_name");
		String branch = text(run, "head_branch");
		String sha = text(run, "head_sha");
		String actor = text(run, "actor", "login");
		Instant startedAt = LenientTimestamps.parseOr(
				Json.firstText(run, new String[] {"run_started_at"}, new String[] {"created_at"}), Instant.now());

		if ("requested".equals(action) || "in_progress".equals(action)) {
			return List.of(event(deliveryId, CiEventType.PIPELINE_STARTED,
					repo, branch, sha, actor, startedAt, null));
		}
		if ("completed".equals(action) && "failure".equals(text(run, "conclusion"))) {
			Instant endedAt = LenientTimestamps.parseOr(text(run, "updated_at"), Instant.now());
			return List.of(event(deliveryId, CiEventType.JOB_FAILED,
					repo, branch, sha, actor, endedAt, positiveMillisBetween(startedAt, endedAt)));
		}
		return List.of();
	}

	private List<CiEvent> workflowJob(String deliveryId, JsonNode payload) {
		JsonNode job = payload.get("workflow_job");
		if (job == null || !"completed".equals(text(payload, "action"))
				|| !"failure".equals(text(job, "conclusion"))) {
			return List.of();
		}
		Instant startedAt = LenientTimestamps.parseOr(text(job, "started_at"), null);
		Instant endedAt = LenientTimestamps.parseOr(text(job, "completed_at"), Instant.now());
		return List.of(event(deliveryId, CiEventType.JOB_FAILED,
				text(payload, "repository", "full_name"),
				text(job, "head_branch"),
				text(job, "head_sha"),
				text(payload, "sender", "login"),
				endedAt,
				startedAt == null ? null : positiveMillisBetween(startedAt, endedAt)));
	}

	private List<CiEvent> deploymentStatus(String deliveryId, JsonNode payload) {
		String state = text(payload, "deployment_status", "state");
		CiEventType type;
		if ("success".equals(state)) {
			type = CiEventType.DEPLOY_SUCCEEDED;
		} else if ("failure".equals(state) || "error".equals(state)) {
			type = CiEventType.DEPLOY_FAILED;
		} else {
			return List.of();
		}
		Instant deployStarted = LenientTimestamps.parseOr(text(payload, "deployment", "created_at"), null);
		Instant statusAt = LenientTimestamps.parseOr(text(payload, "deployment_status", "created_at"), Instant.now());
		return List.of(event(deliveryId, type,
				text(payload, "repository", "full_name"),
				stripRefsHeads(text(payload, "deployment", "ref")),
				text(payload, "deployment", "sha"),
				Json.firstText(payload,
						new String[] {"deployment_status", "creator", "login"},
						new String[] {"sender", "login"}),
				statusAt,
				deployStarted == null ? null : positiveMillisBetween(deployStarted, statusAt)));
	}

	private static Long positiveMillisBetween(Instant start, Instant end) {
		long millis = Duration.between(start, end).toMillis();
		return millis < 0 ? null : millis;
	}

	private static CiEvent event(String deliveryId, CiEventType type, String repo, String branch,
			String sha, String actor, Instant timestamp, Long durationMs) {
		return new CiEvent(UUID.randomUUID(), deliveryId, Provider.GITHUB, type,
				repo == null ? "unknown" : repo,
				branch == null ? "unknown" : branch,
				sha, actor, timestamp, durationMs);
	}
}
