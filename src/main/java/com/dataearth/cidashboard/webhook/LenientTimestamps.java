package com.dataearth.cidashboard.webhook;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

final class LenientTimestamps {

	private static final DateTimeFormatter GITLAB_OFFSET =
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT);
	private static final DateTimeFormatter GITLAB_ZONE_NAME =
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss zzz", Locale.ROOT).withZone(ZoneId.of("UTC"));

	private LenientTimestamps() {
	}

	static Instant parseOr(String raw, Instant fallback) {
		if (raw == null || raw.isBlank()) {
			return fallback;
		}
		try {
			return OffsetDateTime.parse(raw).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		try {
			return OffsetDateTime.parse(raw, GITLAB_OFFSET).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		try {
			return Instant.from(GITLAB_ZONE_NAME.parse(raw));
		} catch (DateTimeParseException ignored) {
			return fallback;
		}
	}
}
