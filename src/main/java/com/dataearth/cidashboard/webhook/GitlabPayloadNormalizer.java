package com.dataearth.cidashboard.webhook;

import static com.dataearth.cidashboard.webhook.Json.firstText;
import static com.dataearth.cidashboard.webhook.Json.stripRefsHeads;
import static com.dataearth.cidashboard.webhook.Json.text;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;
import com.dataearth.cidashboard.event.Provider;
import com.fasterxml.jackson.databind.JsonNode;

@Component
public class GitlabPayloadNormalizer {

	public List<CiEvent> normalize(String eventHeader, String deliveryId, JsonNode payload) {
		if (eventHeader == null || payload == null) {
			return List.of();
		}
		return switch (eventHeader) {
			case "Push Hook" -> push(deliveryId, payload);
			case "Pipeline Hook" -> pipeline(deliveryId, payload);
			case "Job Hook" -> job(deliveryId, payload);
			case "Deployment Hook" -> deployment(deliveryId, payload);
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
		JsonNode commits = payload.get("commits");
		String commitTimestamp = commits != null && commits.isArray() && !commits.isEmpty()
				? text(commits.get(commits.size() - 1), "timestamp")
				: null;
		return List.of(event(deliveryId, CiEventType.PUSH,
				repo(payload),
				stripRefsHeads(ref),
				sha,
				firstText(payload, new String[] {"user_username"}, new String[] {"user_name"}),
				LenientTimestamps.parseOr(commitTimestamp, Instant.now()),
				null));
	}

	private List<CiEvent> pipeline(String deliveryId, JsonNode payload) {
		JsonNode attrs = payload.get("object_attributes");
		if (attrs == null) {
			return List.of();
		}
		String status = text(attrs, "status");
		String branch = stripRefsHeads(text(attrs, "ref"));
		String sha = text(attrs, "sha");
		String actor = text(payload, "user", "username");

		if ("running".equals(status) || "pending".equals(status)) {
			return List.of(event(deliveryId, CiEventType.PIPELINE_STARTED,
					repo(payload), branch, sha, actor,
					LenientTimestamps.parseOr(text(attrs, "created_at"), Instant.now()), null));
		}
		if ("failed".equals(status)) {
			return List.of(event(deliveryId, CiEventType.JOB_FAILED,
					repo(payload), branch, sha, actor,
					LenientTimestamps.parseOr(text(attrs, "finished_at"), Instant.now()),
					secondsToMillis(text(attrs, "duration"))));
		}
		return List.of();
	}

	private List<CiEvent> job(String deliveryId, JsonNode payload) {
		if (!"failed".equals(text(payload, "build_status"))) {
			return List.of();
		}
		return List.of(event(deliveryId, CiEventType.JOB_FAILED,
				repo(payload),
				stripRefsHeads(text(payload, "ref")),
				firstText(payload, new String[] {"sha"}, new String[] {"commit", "sha"}),
				text(payload, "user", "username"),
				LenientTimestamps.parseOr(text(payload, "build_finished_at"), Instant.now()),
				secondsToMillis(text(payload, "build_duration"))));
	}

	private List<CiEvent> deployment(String deliveryId, JsonNode payload) {
		String status = text(payload, "status");
		CiEventType type;
		if ("success".equals(status)) {
			type = CiEventType.DEPLOY_SUCCEEDED;
		} else if ("failed".equals(status)) {
			type = CiEventType.DEPLOY_FAILED;
		} else {
			return List.of();
		}
		return List.of(event(deliveryId, type,
				repo(payload),
				firstText(payload, new String[] {"ref"}, new String[] {"environment"}),
				firstText(payload, new String[] {"sha"}, new String[] {"short_sha"}),
				text(payload, "user", "username"),
				LenientTimestamps.parseOr(text(payload, "status_changed_at"), Instant.now()),
				null));
	}

	private static String repo(JsonNode payload) {
		return firstText(payload,
				new String[] {"project", "path_with_namespace"},
				new String[] {"repository", "name"});
	}

	private static Long secondsToMillis(String seconds) {
		if (seconds == null || seconds.isBlank()) {
			return null;
		}
		try {
			return Math.round(Double.parseDouble(seconds) * 1000d);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static CiEvent event(String deliveryId, CiEventType type, String repo, String branch,
			String sha, String actor, Instant timestamp, Long durationMs) {
		return new CiEvent(UUID.randomUUID(), deliveryId, Provider.GITLAB, type,
				repo == null ? "unknown" : repo,
				branch == null ? "unknown" : branch,
				sha, actor, timestamp, durationMs);
	}
}
