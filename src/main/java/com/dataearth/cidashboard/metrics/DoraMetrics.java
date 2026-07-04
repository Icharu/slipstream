package com.dataearth.cidashboard.metrics;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DoraMetrics(
		int windowDays,
		Instant from,
		Instant to,
		long deploymentsSucceeded,
		long deploymentsFailed,
		double deploymentFrequencyPerDay,
		Long leadTimeAvgMs,
		Long leadTimeP50Ms,
		int leadTimeSamples,
		Double changeFailureRate,
		Long mttrAvgMs,
		int mttrSamples) {
}
