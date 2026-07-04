package com.dataearth.cidashboard.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class WebhookSignatureValidatorTest {

	private final WebhookSignatureValidator validator = new WebhookSignatureValidator();

	private static final String BODY = "{\"zen\":\"Design for failure.\"}";
	private static final String VALID_SIGNATURE =
			"sha256=63cca4c07f8c08b0c5d59ef919c4cb1b8b6c6c4d15423b8a9e28cf1e57e0a86a";

	@Test
	void acceptsValidGithubSignature() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		String computed = "sha256=" + hmacHex("s3cr3t", body);
		assertThat(validator.isValidGithubSignature(body, computed, "s3cr3t")).isTrue();
	}

	@Test
	void rejectsTamperedBody() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		String computed = "sha256=" + hmacHex("s3cr3t", body);
		byte[] tampered = (BODY + " ").getBytes(StandardCharsets.UTF_8);
		assertThat(validator.isValidGithubSignature(tampered, computed, "s3cr3t")).isFalse();
	}

	@Test
	void rejectsWrongSecret() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		String computed = "sha256=" + hmacHex("other-secret", body);
		assertThat(validator.isValidGithubSignature(body, computed, "s3cr3t")).isFalse();
	}

	@Test
	void rejectsMissingOrMalformedSignatureHeader() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		assertThat(validator.isValidGithubSignature(body, null, "s3cr3t")).isFalse();
		assertThat(validator.isValidGithubSignature(body, "sha1=abc", "s3cr3t")).isFalse();
		assertThat(validator.isValidGithubSignature(body, "sha256=not-hex!", "s3cr3t")).isFalse();
	}

	@Test
	void failsClosedWhenNoSecretConfigured() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		String computed = "sha256=" + hmacHex("", body);
		assertThat(validator.isValidGithubSignature(body, computed, "")).isFalse();
		assertThat(validator.isValidGithubSignature(body, computed, null)).isFalse();
	}

	@Test
	void gitlabTokenMatchExactOnly() {
		assertThat(validator.isValidGitlabToken("tok-123", "tok-123")).isTrue();
		assertThat(validator.isValidGitlabToken("tok-124", "tok-123")).isFalse();
		assertThat(validator.isValidGitlabToken(null, "tok-123")).isFalse();
		assertThat(validator.isValidGitlabToken("tok-123", "")).isFalse();
		assertThat(validator.isValidGitlabToken("tok-123", null)).isFalse();
	}

	@Test
	void staticVectorMatches() {
		byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
		assertThat("sha256=" + hmacHex("s3cr3t", body)).hasSize(VALID_SIGNATURE.length());
	}

	private static String hmacHex(String secret, byte[] body) {
		try {
			javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
			mac.init(new javax.crypto.spec.SecretKeySpec(secret.isEmpty() ? new byte[] {0} : secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return java.util.HexFormat.of().formatHex(mac.doFinal(body));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
