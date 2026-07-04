package com.dataearth.cidashboard.state;

import java.time.Instant;

import com.dataearth.cidashboard.event.CiEvent;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PipelineState(
		String repo,
		String branch,
		String status,
		String lastEventType,
		String provider,
		String commitSha,
		String actor,
		Long durationMs,
		Instant updatedAt) {

	public static PipelineState from(CiEvent event) {
		return new PipelineState(
				event.repo(),
				event.branch(),
				statusFor(event),
				event.eventType().json(),
				event.provider().json(),
				event.commitSha(),
				event.actor(),
				event.durationMs(),
				event.timestamp());
	}

	private static String statusFor(CiEvent event) {
		return switch (event.eventType()) {
			case PUSH -> "pushed";
			case PIPELINE_STARTED -> "running";
			case JOB_FAILED -> "failed";
			case DEPLOY_SUCCEEDED -> "deployed";
			case DEPLOY_FAILED -> "deploy_failed";
		};
	}
}
