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

class GitlabPayloadNormalizerTest {

	private final GitlabPayloadNormalizer normalizer = new GitlabPayloadNormalizer();
	private final ObjectMapper mapper = new ObjectMapper();

	@Test
	void normalizesPushHook() {
		List<CiEvent> events = normalizer.normalize("Push Hook", "uuid-1", json("""
				{
				  "ref": "refs/heads/develop",
				  "after": "def456",
				  "user_username": "dora",
				  "project": {"path_with_namespace": "acme/api"},
				  "commits": [
				    {"timestamp": "2026-07-01T08:00:00+00:00"},
				    {"timestamp": "2026-07-01T09:30:00+00:00"}
				  ]
				}
				"""));

		assertThat(events).hasSize(1);
		CiEvent event = events.get(0);
		assertThat(event.provider()).isEqualTo(Provider.GITLAB);
		assertThat(event.eventType()).isEqualTo(CiEventType.PUSH);
		assertThat(event.repo()).isEqualTo("acme/api");
		assertThat(event.branch()).isEqualTo("develop");
		assertThat(event.actor()).isEqualTo("dora");
		assertThat(event.timestamp()).isEqualTo(Instant.parse("2026-07-01T09:30:00Z"));
	}

	@Test
	void runningPipelineHookBecomesPipelineStarted() {
		List<CiEvent> events = normalizer.normalize("Pipeline Hook", "uuid-2", json("""
				{
				  "object_attributes": {
				    "status": "running",
				    "ref": "main",
				    "sha": "aaa111",
				    "created_at": "2026-07-01 10:00:00 UTC"
				  },
				  "user": {"username": "eve"},
				  "project": {"path_with_namespace": "acme/api"}
				}
				"""));

		assertThat(events).hasSize(1);
		assertThat(events.get(0).eventType()).isEqualTo(CiEventType.PIPELINE_STARTED);
		assertThat(events.get(0).timestamp()).isEqualTo(Instant.parse("2026-07-01T10:00:00Z"));
	}

	@Test
	void failedPipelineHookBecomesJobFailedWithDurationInMillis() {
		List<CiEvent> events = normalizer.normalize("Pipeline Hook", "uuid-3", json("""
				{
				  "object_attributes": {
				    "status": "failed",
				    "ref": "main",
				    "sha": "aaa111",
				    "finished_at": "2026-07-01 10:05:00 +0000",
				    "duration": 287
				  },
				  "user": {"username": "eve"},
				  "project": {"path_with_namespace": "acme/api"}
				}
				"""));

		assertThat(events).hasSize(1);
		assertThat(events.get(0).eventType()).isEqualTo(CiEventType.JOB_FAILED);
		assertThat(events.get(0).durationMs()).isEqualTo(287_000L);
	}

	@Test
	void successfulPipelineHookIsIgnored() {
		assertThat(normalizer.normalize("Pipeline Hook", "u", json("""
				{"object_attributes": {"status": "success"}}
				"""))).isEmpty();
	}

	@Test
	void failedJobHookBecomesJobFailed() {
		List<CiEvent> events = normalizer.normalize("Job Hook", "uuid-4", json("""
				{
				  "build_status": "failed",
				  "ref": "main",
				  "sha": "bbb222",
				  "build_duration": 42.5,
				  "build_finished_at": "2026-07-01 11:00:00 UTC",
				  "user": {"username": "frank"},
				  "project": {"path_with_namespace": "acme/api"}
				}
				"""));

		assertThat(events).hasSize(1);
		assertThat(events.get(0).eventType()).isEqualTo(CiEventType.JOB_FAILED);
		assertThat(events.get(0).durationMs()).isEqualTo(42_500L);
	}

	@Test
	void deploymentHookMapsSuccessAndFailure() {
		String template = """
				{
				  "status": "%s",
				  "status_changed_at": "2026-07-01 12:00:00 +0000",
				  "ref": "main",
				  "sha": "ccc333",
				  "user": {"username": "grace"},
				  "project": {"path_with_namespace": "acme/api"}
				}
				""";

		List<CiEvent> ok = normalizer.normalize("Deployment Hook", "u1", json(template.formatted("success")));
		assertThat(ok).hasSize(1);
		assertThat(ok.get(0).eventType()).isEqualTo(CiEventType.DEPLOY_SUCCEEDED);
		assertThat(ok.get(0).timestamp()).isEqualTo(Instant.parse("2026-07-01T12:00:00Z"));

		List<CiEvent> failed = normalizer.normalize("Deployment Hook", "u2", json(template.formatted("failed")));
		assertThat(failed).hasSize(1);
		assertThat(failed.get(0).eventType()).isEqualTo(CiEventType.DEPLOY_FAILED);

		assertThat(normalizer.normalize("Deployment Hook", "u3", json(template.formatted("running")))).isEmpty();
	}

	@Test
	void unknownHooksAreIgnored() {
		assertThat(normalizer.normalize("Note Hook", "u", json("{}"))).isEmpty();
		assertThat(normalizer.normalize(null, "u", json("{}"))).isEmpty();
	}

	private JsonNode json(String raw) {
		try {
			return mapper.readTree(raw);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException(e);
		}
	}
}
