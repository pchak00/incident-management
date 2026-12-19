ALTER TABLE monitored_services
    ADD COLUMN monitoring_revision bigint NOT NULL DEFAULT 0
    CHECK (monitoring_revision >= 0);
