package com.dataearth.cidashboard.metrics;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;

@Component
public class DoraCalculator {

	public DoraMetrics compute(List<CiEvent> events, Instant from, Instant to, int windowDays) {
		List<CiEvent> sorted = events.stream()
				.sorted(Comparator.comparing(CiEvent::timestamp))
				.toList();

		Map<String, Instant> earliestPushByRepoSha = new HashMap<>();
		List<CiEvent> deploysSucceeded = new ArrayList<>();
		long deploysFailed = 0;

		for (CiEvent event : sorted) {
			switch (event.eventType()) {
				case PUSH -> {
					if (event.commitSha() != null) {
						earliestPushByRepoSha.putIfAbsent(event.repo() + "|" + event.commitSha(),
								event.timestamp());
					}
				}
				case DEPLOY_SUCCEEDED -> deploysSucceeded.add(event);
				case DEPLOY_FAILED -> deploysFailed++;
				default -> {  }
			}
		}

		List<Long> leadTimes = leadTimes(deploysSucceeded, earliestPushByRepoSha);
		List<Long> recoveries = recoveryTimes(sorted);

		long succeeded = deploysSucceeded.size();
		long totalDeploys = succeeded + deploysFailed;

		return new DoraMetrics(
				windowDays, from, to,
				succeeded, deploysFailed,
				windowDays == 0 ? 0d : (double) succeeded / windowDays,
				average(leadTimes),
				median(leadTimes),
				leadTimes.size(),
				totalDeploys == 0 ? null : (double) deploysFailed / totalDeploys,
				average(recoveries),
				recoveries.size());
	}

	private static List<Long> leadTimes(List<CiEvent> deploysSucceeded, Map<String, Instant> pushes) {
		List<Long> leadTimes = new ArrayList<>();
		for (CiEvent deploy : deploysSucceeded) {
			if (deploy.commitSha() == null) {
				continue;
			}
			Instant pushedAt = pushes.get(deploy.repo() + "|" + deploy.commitSha());
			if (pushedAt == null) {
				continue;
			}
			long millis = Duration.between(pushedAt, deploy.timestamp()).toMillis();
			if (millis >= 0) {
				leadTimes.add(millis);
			}
		}
		return leadTimes;
	}

	private static List<Long> recoveryTimes(List<CiEvent> sortedEvents) {
		Map<String, Instant> openIncidentByPipeline = new HashMap<>();
		List<Long> recoveries = new ArrayList<>();
		for (CiEvent event : sortedEvents) {
			String pipeline = event.repo() + ":" + event.branch();
			if (event.eventType() == CiEventType.DEPLOY_FAILED) {
				openIncidentByPipeline.putIfAbsent(pipeline, event.timestamp());
			} else if (event.eventType() == CiEventType.DEPLOY_SUCCEEDED) {
				Instant incidentStart = openIncidentByPipeline.remove(pipeline);
				if (incidentStart != null) {
					recoveries.add(Duration.between(incidentStart, event.timestamp()).toMillis());
				}
			}
		}
		return recoveries;
	}

	private static Long average(List<Long> values) {
		return values.isEmpty()
				? null
				: Math.round(values.stream().mapToLong(Long::longValue).average().orElse(0));
	}

	private static Long median(List<Long> values) {
		if (values.isEmpty()) {
			return null;
		}
		List<Long> sorted = values.stream().sorted().toList();
		int middle = sorted.size() / 2;
		return sorted.size() % 2 == 1
				? sorted.get(middle)
				: (sorted.get(middle - 1) + sorted.get(middle)) / 2;
	}
}
