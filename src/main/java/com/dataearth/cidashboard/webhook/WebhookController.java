package com.dataearth.cidashboard.webhook;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dataearth.cidashboard.config.CiDashboardProperties;
import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.kafka.CiEventProducer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/webhooks")
public class WebhookController {

	private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
	static final int MAX_PAYLOAD_BYTES = 1_000_000;

	private final WebhookSignatureValidator validator;
	private final GithubPayloadNormalizer githubNormalizer;
	private final GitlabPayloadNormalizer gitlabNormalizer;
	private final CiEventProducer producer;
	private final CiDashboardProperties props;
	private final ObjectMapper objectMapper;

	public WebhookController(WebhookSignatureValidator validator,
			GithubPayloadNormalizer githubNormalizer,
			GitlabPayloadNormalizer gitlabNormalizer,
			CiEventProducer producer,
			CiDashboardProperties props,
			ObjectMapper objectMapper) {
		this.validator = validator;
		this.githubNormalizer = githubNormalizer;
		this.gitlabNormalizer = gitlabNormalizer;
		this.producer = producer;
		this.props = props;
		this.objectMapper = objectMapper;
	}

	@PostMapping("/github")
	public ResponseEntity<Map<String, Object>> github(
			@RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
			@RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
			@RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
			@RequestBody byte[] rawBody) {
		if (rawBody.length > MAX_PAYLOAD_BYTES) {
			return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "payload too large"));
		}
		if (!validator.isValidGithubSignature(rawBody, signature, props.webhooks().githubSecret())) {
			log.warn("Rejected GitHub webhook: invalid or missing X-Hub-Signature-256 (delivery={})", deliveryId);
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid signature"));
		}
		return accept(githubNormalizer.normalize(eventType, orRandom(deliveryId), parse(rawBody)), eventType);
	}

	@PostMapping("/gitlab")
	public ResponseEntity<Map<String, Object>> gitlab(
			@RequestHeader(value = "X-Gitlab-Token", required = false) String token,
			@RequestHeader(value = "X-Gitlab-Event", required = false) String eventType,
			@RequestHeader(value = "X-Gitlab-Event-UUID", required = false) String deliveryId,
			@RequestBody byte[] rawBody) {
		if (rawBody.length > MAX_PAYLOAD_BYTES) {
			return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "payload too large"));
		}
		if (!validator.isValidGitlabToken(token, props.webhooks().gitlabToken())) {
			log.warn("Rejected GitLab webhook: invalid or missing X-Gitlab-Token (delivery={})", deliveryId);
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid token"));
		}
		return accept(gitlabNormalizer.normalize(eventType, orRandom(deliveryId), parse(rawBody)), eventType);
	}

	private ResponseEntity<Map<String, Object>> accept(List<CiEvent> events, String providerEventType) {
		if (events.isEmpty()) {
			return ResponseEntity.accepted()
					.body(Map.of("accepted", 0, "ignored", providerEventType == null ? "unknown" : providerEventType));
		}
		events.forEach(producer::send);
		return ResponseEntity.accepted().body(Map.of("accepted", events.size()));
	}

	private JsonNode parse(byte[] rawBody) {
		try {
			return objectMapper.readTree(rawBody);
		} catch (IOException e) {
			throw new MalformedPayloadException();
		}
	}

	private static String orRandom(String deliveryId) {
		return deliveryId == null || deliveryId.isBlank() ? UUID.randomUUID().toString() : deliveryId;
	}

	@org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.BAD_REQUEST)
	static class MalformedPayloadException extends RuntimeException {
	}
}
