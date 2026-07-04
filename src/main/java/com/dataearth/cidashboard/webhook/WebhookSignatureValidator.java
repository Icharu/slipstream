package com.dataearth.cidashboard.webhook;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

@Component
public class WebhookSignatureValidator {

	private static final String GITHUB_SIGNATURE_PREFIX = "sha256=";

	public boolean isValidGithubSignature(byte[] rawBody, String signatureHeader, String secret) {
		if (secret == null || secret.isBlank()
				|| signatureHeader == null || !signatureHeader.startsWith(GITHUB_SIGNATURE_PREFIX)) {
			return false;
		}
		byte[] provided;
		try {
			provided = HexFormat.of().parseHex(signatureHeader.substring(GITHUB_SIGNATURE_PREFIX.length()));
		} catch (IllegalArgumentException malformedHex) {
			return false;
		}
		return MessageDigest.isEqual(hmacSha256(secret, rawBody), provided);
	}

	public boolean isValidGitlabToken(String tokenHeader, String configuredToken) {
		if (configuredToken == null || configuredToken.isBlank() || tokenHeader == null) {
			return false;
		}
		return MessageDigest.isEqual(
				tokenHeader.getBytes(StandardCharsets.UTF_8),
				configuredToken.getBytes(StandardCharsets.UTF_8));
	}

	private byte[] hmacSha256(String secret, byte[] payload) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return mac.doFinal(payload);
		} catch (NoSuchAlgorithmException | InvalidKeyException e) {
			throw new IllegalStateException("HMAC-SHA256 unavailable", e);
		}
	}
}
