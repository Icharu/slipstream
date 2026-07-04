package com.dataearth.cidashboard.simulator;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.dataearth.cidashboard.config.CiDashboardProperties;
import com.dataearth.cidashboard.event.Provider;

@Component
@Profile("simulator")
public class WebhookSimulator {

	private static final Logger log = LoggerFactory.getLogger(WebhookSimulator.class);
	private static final String[] ACTORS = {"alice", "bob", "carol", "dave", "erin", "mallory"};

	private enum Phase { IDLE, PUSHED, RUNNING }

	private static final class PipelineSim {
		final String repo;
		final String branch;
		final Provider provider;
		Phase phase = Phase.IDLE;
		String sha;
		String actor;
		Instant pushedAt;
		boolean lastDeployFailed;

		PipelineSim(String repo, String branch, Provider provider) {
			this.repo = repo;
			this.branch = branch;
			this.provider = provider;
		}
	}

	private final List<PipelineSim> pipelines = new ArrayList<>();
	private final Random random = new Random();
	private final RestClient restClient;
	private final CiDashboardProperties props;

	public WebhookSimulator(CiDashboardProperties props, @Value("${server.port:8090}") int port) {
		this.props = props;
		this.restClient = RestClient.create("http://localhost:" + port);
		pipelines.add(new PipelineSim("acme/checkout", "main", Provider.GITHUB));
		pipelines.add(new PipelineSim("acme/checkout", "develop", Provider.GITHUB));
		pipelines.add(new PipelineSim("acme/payments", "main", Provider.GITHUB));
		pipelines.add(new PipelineSim("platform/edge-gateway", "main", Provider.GITLAB));
		pipelines.add(new PipelineSim("platform/ml-scoring", "main", Provider.GITLAB));
		pipelines.add(new PipelineSim("platform/ml-scoring", "release", Provider.GITLAB));
	}

	@Scheduled(fixedDelay = 4_000, initialDelay = 8_000)
	void tick() {
		PipelineSim sim = pipelines.get(random.nextInt(pipelines.size()));
		try {
			switch (sim.phase) {
				case IDLE -> {
					sim.sha = randomSha();
					sim.actor = ACTORS[random.nextInt(ACTORS.length)];
					sim.pushedAt = Instant.now().minus(Duration.ofMinutes(2 + random.nextInt(45)));
					sendPush(sim);
					sim.phase = Phase.PUSHED;
				}
				case PUSHED -> {
					sendPipelineStarted(sim);
					sim.phase = Phase.RUNNING;
				}
				case RUNNING -> {
					finishRun(sim);
					sim.phase = Phase.IDLE;
				}
			}
		} catch (RuntimeException e) {
			log.warn("Simulator tick failed for {}:{} — {}", sim.repo, sim.branch, e.getMessage());
			sim.phase = Phase.IDLE;
		}
	}

	private void finishRun(PipelineSim sim) {
		int roll = random.nextInt(100);
		boolean recoveryBias = sim.lastDeployFailed;
		if (recoveryBias ? roll < 85 : roll < 60) {
			sendDeployResult(sim, true);
			sim.lastDeployFailed = false;
		} else if (roll < (recoveryBias ? 95 : 80)) {
			sendDeployResult(sim, false);
			sim.lastDeployFailed = true;
		} else {
			sendJobFailed(sim);
		}
	}

	private void sendPush(PipelineSim sim) {
		if (sim.provider == Provider.GITHUB) {
			sendGithub("push", """
					{
					  "ref": "refs/heads/%s",
					  "after": "%s",
					  "repository": {"full_name": "%s"},
					  "pusher": {"name": "%s"},
					  "head_commit": {"timestamp": "%s"}
					}""".formatted(sim.branch, sim.sha, sim.repo, sim.actor, sim.pushedAt));
		} else {
			sendGitlab("Push Hook", """
					{
					  "ref": "refs/heads/%s",
					  "after": "%s",
					  "user_username": "%s",
					  "project": {"path_with_namespace": "%s"},
					  "commits": [{"timestamp": "%s"}]
					}""".formatted(sim.branch, sim.sha, sim.actor, sim.repo, sim.pushedAt));
		}
	}

	private void sendPipelineStarted(PipelineSim sim) {
		if (sim.provider == Provider.GITHUB) {
			sendGithub("workflow_run", """
					{
					  "action": "requested",
					  "repository": {"full_name": "%s"},
					  "workflow_run": {
					    "head_branch": "%s",
					    "head_sha": "%s",
					    "run_started_at": "%s",
					    "actor": {"login": "%s"}
					  }
					}""".formatted(sim.repo, sim.branch, sim.sha, Instant.now(), sim.actor));
		} else {
			sendGitlab("Pipeline Hook", """
					{
					  "object_attributes": {
					    "status": "running",
					    "ref": "%s",
					    "sha": "%s",
					    "created_at": "%s"
					  },
					  "user": {"username": "%s"},
					  "project": {"path_with_namespace": "%s"}
					}""".formatted(sim.branch, sim.sha, Instant.now(), sim.actor, sim.repo));
		}
	}

	private void sendJobFailed(PipelineSim sim) {
		long durationSeconds = 30 + random.nextInt(600);
		if (sim.provider == Provider.GITHUB) {
			Instant end = Instant.now();
			sendGithub("workflow_run", """
					{
					  "action": "completed",
					  "repository": {"full_name": "%s"},
					  "workflow_run": {
					    "head_branch": "%s",
					    "head_sha": "%s",
					    "conclusion": "failure",
					    "run_started_at": "%s",
					    "updated_at": "%s",
					    "actor": {"login": "%s"}
					  }
					}""".formatted(sim.repo, sim.branch, sim.sha,
					end.minusSeconds(durationSeconds), end, sim.actor));
		} else {
			sendGitlab("Pipeline Hook", """
					{
					  "object_attributes": {
					    "status": "failed",
					    "ref": "%s",
					    "sha": "%s",
					    "finished_at": "%s",
					    "duration": %d
					  },
					  "user": {"username": "%s"},
					  "project": {"path_with_namespace": "%s"}
					}""".formatted(sim.branch, sim.sha, Instant.now(), durationSeconds, sim.actor, sim.repo));
		}
	}

	private void sendDeployResult(PipelineSim sim, boolean success) {
		if (sim.provider == Provider.GITHUB) {
			sendGithub("deployment_status", """
					{
					  "deployment_status": {
					    "state": "%s",
					    "created_at": "%s",
					    "creator": {"login": "%s"}
					  },
					  "deployment": {
					    "ref": "%s",
					    "sha": "%s",
					    "created_at": "%s"
					  },
					  "repository": {"full_name": "%s"}
					}""".formatted(success ? "success" : "failure", Instant.now(), sim.actor,
					sim.branch, sim.sha, Instant.now().minusSeconds(60 + random.nextInt(240)), sim.repo));
		} else {
			sendGitlab("Deployment Hook", """
					{
					  "status": "%s",
					  "status_changed_at": "%s",
					  "ref": "%s",
					  "sha": "%s",
					  "user": {"username": "%s"},
					  "project": {"path_with_namespace": "%s"}
					}""".formatted(success ? "success" : "failed", Instant.now(),
					sim.branch, sim.sha, sim.actor, sim.repo));
		}
	}

	private void sendGithub(String eventType, String body) {
		byte[] raw = body.getBytes(StandardCharsets.UTF_8);
		restClient.post().uri("/webhooks/github")
				.contentType(MediaType.APPLICATION_JSON)
				.header("X-GitHub-Event", eventType)
				.header("X-GitHub-Delivery", UUID.randomUUID().toString())
				.header("X-Hub-Signature-256", "sha256=" + hmacHex(props.webhooks().githubSecret(), raw))
				.body(raw)
				.retrieve()
				.toBodilessEntity();
	}

	private void sendGitlab(String eventType, String body) {
		restClient.post().uri("/webhooks/gitlab")
				.contentType(MediaType.APPLICATION_JSON)
				.header("X-Gitlab-Event", eventType)
				.header("X-Gitlab-Event-UUID", UUID.randomUUID().toString())
				.header("X-Gitlab-Token", props.webhooks().gitlabToken())
				.body(body.getBytes(StandardCharsets.UTF_8))
				.retrieve()
				.toBodilessEntity();
	}

	private String randomSha() {
		byte[] bytes = new byte[20];
		random.nextBytes(bytes);
		return HexFormat.of().formatHex(bytes);
	}

	private static String hmacHex(String secret, byte[] payload) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(payload));
		} catch (NoSuchAlgorithmException | InvalidKeyException e) {
			throw new IllegalStateException("HMAC-SHA256 unavailable", e);
		}
	}
}
