package com.dataearth.cidashboard.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.event.CiEventType;
import com.dataearth.cidashboard.event.Provider;

@Repository
public class CiEventRepository {

	private final JdbcClient jdbc;

	public CiEventRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public boolean insert(CiEvent event) {
		int rows = jdbc.sql("""
				INSERT INTO ci_events
				  (event_id, delivery_id, provider, event_type, repo, branch,
				   commit_sha, actor, event_timestamp, duration_ms)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.params(event.eventId(), event.deliveryId(),
						event.provider().json(), event.eventType().json(),
						event.repo(), event.branch(), event.commitSha(), event.actor(),
						Timestamp.from(event.timestamp()), event.durationMs())
				.update();
		return rows > 0;
	}

	public List<CiEvent> findSince(Instant from) {
		return jdbc.sql("""
				SELECT event_id, delivery_id, provider, event_type, repo, branch,
				       commit_sha, actor, event_timestamp, duration_ms
				FROM ci_events
				WHERE event_timestamp >= ?
				ORDER BY event_timestamp
				""")
				.param(Timestamp.from(from))
				.query((rs, rowNum) -> new CiEvent(
						rs.getObject("event_id", UUID.class),
						rs.getString("delivery_id"),
						Provider.valueOf(rs.getString("provider").toUpperCase(java.util.Locale.ROOT)),
						CiEventType.valueOf(rs.getString("event_type").toUpperCase(java.util.Locale.ROOT)),
						rs.getString("repo"),
						rs.getString("branch"),
						rs.getString("commit_sha"),
						rs.getString("actor"),
						rs.getTimestamp("event_timestamp").toInstant(),
						rs.getObject("duration_ms", Long.class)))
				.list();
	}

	public long count() {
		return jdbc.sql("SELECT count(*) FROM ci_events").query(Long.class).single();
	}
}
