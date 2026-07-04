CREATE TABLE ci_events (
    id              BIGSERIAL PRIMARY KEY,
    event_id        UUID         NOT NULL UNIQUE,
    delivery_id     VARCHAR(255),
    provider        VARCHAR(16)  NOT NULL,
    event_type      VARCHAR(32)  NOT NULL,
    repo            VARCHAR(255) NOT NULL,
    branch          VARCHAR(255) NOT NULL,
    commit_sha      VARCHAR(64),
    actor           VARCHAR(255),
    event_timestamp TIMESTAMPTZ  NOT NULL,
    duration_ms     BIGINT,
    received_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_ci_events_repo_branch_ts ON ci_events (repo, branch, event_timestamp);
CREATE INDEX idx_ci_events_type_ts ON ci_events (event_type, event_timestamp);
CREATE INDEX idx_ci_events_commit ON ci_events (commit_sha) WHERE commit_sha IS NOT NULL;
