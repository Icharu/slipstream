package com.dataearth.cidashboard.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.dataearth.cidashboard.metrics.DoraMetrics;

@Repository
public class DoraSnapshotRepository {

	private final JdbcClient jdbc;

	public DoraSnapshotRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(DoraMetrics metrics) {
		jdbc.sql("""
				INSERT INTO dora_snapshots
				  (window_days, deployments, deployment_frequency_day,
				   lead_time_avg_ms, lead_time_p50_ms, change_failure_rate, mttr_avg_ms)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""")
				.params(metrics.windowDays(),
						metrics.deploymentsSucceeded() + metrics.deploymentsFailed(),
						metrics.deploymentFrequencyPerDay(),
						metrics.leadTimeAvgMs(),
						metrics.leadTimeP50Ms(),
						metrics.changeFailureRate(),
						metrics.mttrAvgMs())
				.update();
	}
}
