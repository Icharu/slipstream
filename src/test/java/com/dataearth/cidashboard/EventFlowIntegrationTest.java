package com.dataearth.cidashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.dataearth.cidashboard.persistence.CiEventRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class EventFlowIntegrationTest {

	private static final String GITHUB_SECRET = "it-github-secret";

	@Container
	static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Container
	@SuppressWarnings("resource")
	static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
			.withExposedPorts(6379);

	@DynamicPropertySource
	static void wireContainers(DynamicPropertyRegistry registry) {
		registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.data.redis.host", REDIS::getHost);
		registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
		registry.add("ci-dashboard.webhooks.github-secret", () -> GITHUB_SECRET);
		registry.add("ci-dashboard.webhooks.gitlab-token", () -> "it-gitlab-token");
	}

	@Autowired
	TestRestTemplate rest;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	CiEventRepository repository;

	@Test
	void signedWebhookFlowsThroughKafkaIntoRedisAndPostgres() {
		String repo = "it-org/it-repo-" + UUID.randomUUID().toString().substring(0, 8);
		String sha = "feedface0000000000000000000000000000beef";
		Instant pushedAt = Instant.now().minus(Duration.ofMinutes(10));

		postGithub("push", UUID.randomUUID().toString(), """
				{
				  "ref": "refs/heads/main",
				  "after": "%s",
				  "repository": {"full_name": "%s"},
				  "pusher": {"name": "it-user"},
				  "head_commit": {"timestamp": "%s"}
				}""".formatted(sha, repo, pushedAt));

		String deployDelivery = UUID.randomUUID().toString();
		String deployBody = """
				{
				  "deployment_status": {"state": "success", "created_at": "%s", "creator": {"login": "it-user"}},
				  "deployment": {"ref": "main", "sha": "%s", "created_at": "%s"},
				  "repository": {"full_name": "%s"}
				}""".formatted(Instant.now(), sha, Instant.now().minusSeconds(120), repo);
		postGithub("deployment_status", deployDelivery, deployBody);

		String key = "pipeline:" + repo + ":main";
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
			String state = redis.opsForValue().get(key);
			assertThat(state).isNotNull().contains("\"status\":\"deployed\"").contains(sha);
		});

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
				assertThat(eventCountFor(repo)).isEqualTo(2));

		postGithub("deployment_status", deployDelivery, deployBody);
		try {
			Thread.sleep(3000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		assertThat(eventCountFor(repo)).isEqualTo(2);

		ResponseEntity<String> pipelines = rest.getForEntity("/api/pipelines", String.class);
		assertThat(pipelines.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(pipelines.getBody()).contains(repo).contains("deployed");

		ResponseEntity<String> dora = rest.getForEntity("/api/metrics/dora?window=7d", String.class);
		assertThat(dora.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(dora.getBody())
				.contains("\"deployments_succeeded\":")
				.contains("\"lead_time_p50_ms\":");
	}

	@Test
	void invalidSignatureIsRejectedBeforeProcessing() {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		headers.set("X-GitHub-Event", "push");
		headers.set("X-GitHub-Delivery", UUID.randomUUID().toString());
		headers.set("X-Hub-Signature-256", "sha256=" + "00".repeat(32));

		ResponseEntity<String> response = rest.postForEntity("/webhooks/github",
				new HttpEntity<>("{\"ref\":\"refs/heads/main\"}", headers), String.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void invalidDoraWindowIsRejected() {
		ResponseEntity<String> response = rest.getForEntity("/api/metrics/dora?window=90d", String.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	private long eventCountFor(String repo) {
		return repository.findSince(Instant.now().minus(Duration.ofDays(1))).stream()
				.filter(e -> repo.equals(e.repo()))
				.count();
	}

	private void postGithub(String eventType, String deliveryId, String body) {
		byte[] raw = body.getBytes(StandardCharsets.UTF_8);
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		headers.set("X-GitHub-Event", eventType);
		headers.set("X-GitHub-Delivery", deliveryId);
		headers.set("X-Hub-Signature-256", "sha256=" + hmacHex(raw));
		ResponseEntity<String> response = rest.postForEntity("/webhooks/github",
				new HttpEntity<>(raw, headers), String.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
	}

	private static String hmacHex(byte[] payload) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(GITHUB_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(payload));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
