-- Registre des campagnes (gestion applicative) et historique des traitements.
-- Les données scientifiques sont stockées dans ClickHouse (base mirage).

CREATE TABLE IF NOT EXISTS campaign (
    id            BIGSERIAL PRIMARY KEY,
    campaign_id   TEXT NOT NULL UNIQUE,
    path          TEXT NOT NULL,
    profile       TEXT NOT NULL,
    algorithm     TEXT,
    charset       TEXT,
    workers       INTEGER,
    status        TEXT,
    discovered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    scanned_at    TIMESTAMPTZ,
    metadata_json JSONB,
    report_json   JSONB
);

CREATE TABLE IF NOT EXISTS etl_run (
    id          BIGSERIAL PRIMARY KEY,
    campaign_id TEXT NOT NULL,
    step        TEXT NOT NULL,
    status      TEXT NOT NULL,
    message     TEXT,
    started_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_etl_run_campaign ON etl_run (campaign_id, started_at);
