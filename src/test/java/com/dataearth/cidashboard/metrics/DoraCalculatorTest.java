package com.dataearth.cidashboard.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;
import com.dataearth.cidashboard.event.Provider;

class DoraCalculatorTest {

	private static final Instant T0 = Instant.parse("2026-07-01T00:00:00Z");
	private static final Instant FROM = T0.minusSeconds(3600);
	private static final Instant TO = T0.plusSeconds(7 * 24 * 3600);

	private final DoraCalculator calculator = new DoraCalculator();

	@Test
	void emptyWindowYieldsZerosAndNulls() {
		DoraMetrics metrics = calculator.compute(List.of(), FROM, TO, 7);

		assertThat(metrics.deploymentsSucceeded()).isZero();
		assertThat(metrics.deploymentFrequencyPerDay()).isZero();
		assertThat(metrics.leadTimeAvgMs()).isNull();
		assertThat(metrics.leadTimeP50Ms()).isNull();
		assertThat(metrics.changeFailureRate()).isNull();
		assertThat(metrics.mttrAvgMs()).isNull();
	}

	@Test
	void deploymentFrequencyIsSuccessCountOverWindow() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "sha1", minutes(0), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "main", "sha2", minutes(60), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/api", "main", "sha3", minutes(120), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/api", "main", "sha4", minutes(180), CiEventType.DEPLOY_FAILED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.deploymentsSucceeded()).isEqualTo(3);
		assertThat(metrics.deploymentsFailed()).isEqualTo(1);
		assertThat(metrics.deploymentFrequencyPerDay()).isCloseTo(3d / 7d, offset(1e-9));
	}

	@Test
	void leadTimePairsPushWithDeployOfSameRepoAndCommit() {
		List<CiEvent> events = List.of(
				push("acme/shop", "main", "sha1", minutes(0)),
				deploy("acme/shop", "main", "sha1", minutes(30), CiEventType.DEPLOY_SUCCEEDED),
				push("acme/shop", "main", "sha2", minutes(40)),
				deploy("acme/shop", "main", "sha2", minutes(100), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "main", "sha-unseen", minutes(120), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.leadTimeSamples()).isEqualTo(2);
		assertThat(metrics.leadTimeAvgMs()).isEqualTo((30 * 60_000L + 60 * 60_000L) / 2);
		assertThat(metrics.leadTimeP50Ms()).isEqualTo((30 * 60_000L + 60 * 60_000L) / 2);
	}

	@Test
	void leadTimeUsesEarliestPushOfACommitAndIgnoresCrossRepoSha() {
		List<CiEvent> events = List.of(
				push("acme/shop", "main", "sha1", minutes(0)),
				push("acme/shop", "feature", "sha1", minutes(10)),
				push("acme/api", "main", "shaX", minutes(0)),
				deploy("acme/shop", "main", "sha1", minutes(20), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.leadTimeSamples()).isEqualTo(1);
		assertThat(metrics.leadTimeAvgMs()).isEqualTo(20 * 60_000L);
	}

	@Test
	void changeFailureRateIsFailedOverTotalDeploys() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "s1", minutes(0), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "main", "s2", minutes(10), CiEventType.DEPLOY_FAILED),
				deploy("acme/shop", "main", "s3", minutes(20), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "main", "s4", minutes(30), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.changeFailureRate()).isCloseTo(0.25, offset(1e-9));
	}

	@Test
	void mttrMeasuresFirstFailureToNextSuccessPerPipeline() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "s1", minutes(0), CiEventType.DEPLOY_FAILED),
				deploy("acme/shop", "main", "s2", minutes(45), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "dev", "s3", minutes(10), CiEventType.DEPLOY_FAILED),
				deploy("acme/shop", "dev", "s4", minutes(25), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.mttrSamples()).isEqualTo(2);
		assertThat(metrics.mttrAvgMs()).isEqualTo((45 * 60_000L + 15 * 60_000L) / 2);
	}

	@Test
	void consecutiveFailuresFormOneIncidentFromFirstFailure() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "s1", minutes(0), CiEventType.DEPLOY_FAILED),
				deploy("acme/shop", "main", "s2", minutes(10), CiEventType.DEPLOY_FAILED),
				deploy("acme/shop", "main", "s3", minutes(30), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.mttrSamples()).isEqualTo(1);
		assertThat(metrics.mttrAvgMs()).isEqualTo(30 * 60_000L);
	}

	@Test
	void unresolvedIncidentContributesNoMttrSample() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "s1", minutes(0), CiEventType.DEPLOY_FAILED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.mttrSamples()).isZero();
		assertThat(metrics.mttrAvgMs()).isNull();
		assertThat(metrics.changeFailureRate()).isEqualTo(1.0);
	}

	@Test
	void medianOfOddSampleCountIsMiddleValue() {
		List<CiEvent> events = List.of(
				push("r", "b", "a", minutes(0)),
				deploy("r", "b", "a", minutes(10), CiEventType.DEPLOY_SUCCEEDED),
				push("r", "b", "b", minutes(0)),
				deploy("r", "b", "b", minutes(20), CiEventType.DEPLOY_SUCCEEDED),
				push("r", "b", "c", minutes(0)),
				deploy("r", "b", "c", minutes(90), CiEventType.DEPLOY_SUCCEEDED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.leadTimeP50Ms()).isEqualTo(20 * 60_000L);
		assertThat(metrics.leadTimeAvgMs()).isEqualTo(40 * 60_000L);
	}

	@Test
	void eventsArrivingOutOfOrderAreSortedBeforeComputing() {
		List<CiEvent> events = List.of(
				deploy("acme/shop", "main", "s2", minutes(45), CiEventType.DEPLOY_SUCCEEDED),
				deploy("acme/shop", "main", "s1", minutes(0), CiEventType.DEPLOY_FAILED));

		DoraMetrics metrics = calculator.compute(events, FROM, TO, 7);

		assertThat(metrics.mttrSamples()).isEqualTo(1);
		assertThat(metrics.mttrAvgMs()).isEqualTo(45 * 60_000L);
	}

	private static Instant minutes(long minutesAfterT0) {
		return T0.plusSeconds(minutesAfterT0 * 60);
	}

	private static CiEvent push(String repo, String branch, String sha, Instant at) {
		return new CiEvent(UUID.randomUUID(), "d", Provider.GITHUB, CiEventType.PUSH,
				repo, branch, sha, "dev", at, null);
	}

	private static CiEvent deploy(String repo, String branch, String sha, Instant at, CiEventType type) {
		return new CiEvent(UUID.randomUUID(), "d", Provider.GITHUB, type,
				repo, branch, sha, "dev", at, null);
	}
}
