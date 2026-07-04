package com.dataearth.cidashboard.event;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CiEvent(
		UUID eventId,
		String deliveryId,
		Provider provider,
		CiEventType eventType,
		String repo,
		String branch,
		String commitSha,
		String actor,
		Instant timestamp,
		Long durationMs) {

	public String partitionKey() {
		return repo + ":" + branch;
	}
}
