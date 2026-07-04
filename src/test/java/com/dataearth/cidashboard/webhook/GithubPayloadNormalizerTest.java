package com.dataearth.cidashboard.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;
import com.dataearth.cidashboard.event.Provider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class GithubPayloadNormalizerTest {

	private final GithubPayloadNormalizer normalizer = new GithubPayloadNormalizer();
	private final ObjectMapper mapper = new ObjectMapper();

	@Test
	void normalizesPushEvent() {
		List<CiEvent> events = normalizer.normalize("push", "delivery-1", json("""
				{
				  "ref": "refs/heads/main",
				  "after": "abc123def456",
				  "repository": {"full_name": "acme/shop"},
				  "pusher": {"name": "alice"},
				  "head_commit": {"timestamp": "2026-07-01T10:15:30Z"}
				}
				"""));

		assertThat(events).hasSize(1);
		CiEvent event = events.get(0);
		assertThat(event.eventType()).isEqualTo(CiEventType.PUSH);
		assertThat(event.provider()).isEqualTo(Provider.GITHUB);
		assertThat(event.repo()).isEqualTo("acme/shop");
		assertThat(event.branch()).isEqualTo("main");
		assertThat(event.commitSha()).isEqualTo("abc123def456");
		assertThat(event.actor()).isEqualTo("alice");
		assertThat(event.timestamp()).isEqualTo(Instant.parse("2026-07-01T10:15:30Z"));
		assertThat(event.deliveryId()).isEqualTo("delivery-1");
		assertThat(event.durationMs()).isNull();
		assertThat(event.eventId()).isNotNull();
	}

	@Test
	void ignoresTagPushAndBranchDeletion() {
		assertThat(normalizer.normalize("push", "d", json("""
				{"ref": "refs/tags/v1.0", "after": "abc"}
				"""))).isEmpty();
		assertThat(normalizer.normalize("push", "d", json("""
				{"ref": "refs/heads/gone", "after": "0000000000000000000000000000000000000000"}
				"""))).isEmpty();
	}

	@Test
	void workflowRunRequestedBecomesPipelineStarted() {
		List<CiEvent> events = normalizer.normalize("workflow_run", "d2", json("""
				{
				  "action": "requested",
				  "repository": {"full_name": "acme/shop"},
				  "workflow_run": {
				    "head_branch": "main",
				    "head_sha": "abc123",
				    "run_started_at": "2026-07-01T10:00:00Z",
				    "actor": {"login": "bob"}
				  }
				}
				"""));

		assertThat(events).hasSize(1);
		assertThat(events.get(0).eventType()).isEqualTo(CiEventType.PIPELINE_STARTED);
		assertThat(events.get(0).timestamp()).isEqualTo(Instant.parse("2026-07-01T10:00:00Z"));
	}

	@Test
	void failedWorkflowRunBecomesJobFailedWithDuration() {
		List<CiEvent> events = normalizer.normalize("workflow_run", "d3", json("""
				{
				  "action": "completed",
				  "repository": {"full_name": "acme/shop"},
				  "workflow_run": {
				    "head_branch": "main",
				    "head_sha": "abc123",
				    "conclusion": "failure",
				    "run_started_at": "2026-07-01T10:00:00Z",
				    "updated_at": "2026-07-01T10:04:30Z",
				    "actor": {"login": "bob"}
				  }
				}
				"""));

		assertThat(events).hasSize(1);
		assertThat(events.get(0).eventType()).isEqualTo(CiEventType.JOB_FAILED);
		assertThat(events.get(0).durationMs()).isEqualTo(270_000L);
	}

	@Test
	void successfulWorkflowRunIsIgnored() {
		assertThat(normalizer.normalize("workflow_run", "d", json("""
				{
				  "action": "completed",
				  "workflow_run": {"conclusion": "success"}
				}
				"""))).isEmpty();
	}

	@Test
	void deploymentStatusSuccessAndFailure() {
		String template = """
				{
				  "deployment_status": {
				    "state": "%s",
				    "created_at": "2026-07-01T12:10:00Z",
				    "creator": {"login": "carol"}
				  },
				  "deployment": {
				    "ref": "main",
				    "sha": "abc999",
				    "created_at": "2026-07-01T12:00:00Z"
				  },
				  "repository": {"full_name": "acme/shop"}
				}
				""";

		List<CiEvent> ok = normalizer.normalize("deployment_status", "d4", json(template.formatted("success")));
		assertThat(ok).hasSize(1);
		assertThat(ok.get(0).eventType()).isEqualTo(CiEventType.DEPLOY_SUCCEEDED);
		assertThat(ok.get(0).durationMs()).isEqualTo(600_000L);
		assertThat(ok.get(0).actor()).isEqualTo("carol");

		List<CiEvent> failed = normalizer.normalize("deployment_status", "d5", json(template.formatted("failure")));
		assertThat(failed).hasSize(1);
		assertThat(failed.get(0).eventType()).isEqualTo(CiEventType.DEPLOY_FAILED);

		assertThat(normalizer.normalize("deployment_status", "d6", json(template.formatted("pending")))).isEmpty();
	}

	@Test
	void unknownEventTypesAreIgnored() {
		assertThat(normalizer.normalize("issues", "d", json("{}"))).isEmpty();
		assertThat(normalizer.normalize(null, "d", json("{}"))).isEmpty();
	}

	@Test
	void missingRepoFallsBackToUnknownInsteadOfFailing() {
		List<CiEvent> events = normalizer.normalize("push", "d", json("""
				{"ref": "refs/heads/main", "after": "abc"}
				"""));
		assertThat(events).hasSize(1);
		assertThat(events.get(0).repo()).isEqualTo("unknown");
	}

	private JsonNode json(String raw) {
		try {
			return mapper.readTree(raw);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException(e);
		}
	}
}
