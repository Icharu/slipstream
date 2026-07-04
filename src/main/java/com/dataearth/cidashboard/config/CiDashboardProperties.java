package com.dataearth.cidashboard.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ci-dashboard")
public record CiDashboardProperties(
		Topics topics,
		Redis redis,
		Webhooks webhooks) {

	public record Topics(String events, String deadLetter) {
	}

	public record Redis(Duration liveStateTtl, Duration dedupeTtl) {
	}

	public record Webhooks(String githubSecret, String gitlabToken, RateLimit rateLimit) {

		public record RateLimit(int capacity, double refillPerSecond) {
		}
	}
}
