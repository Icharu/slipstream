CREATE TABLE dora_snapshots (
    id                        BIGSERIAL PRIMARY KEY,
    window_days               INT         NOT NULL,
    deployments               BIGINT      NOT NULL,
    deployment_frequency_day  NUMERIC     NOT NULL,
    lead_time_avg_ms          BIGINT,
    lead_time_p50_ms          BIGINT,
    change_failure_rate       NUMERIC,
    mttr_avg_ms               BIGINT,
    computed_at               TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_dora_snapshots_window_ts ON dora_snapshots (window_days, computed_at);
