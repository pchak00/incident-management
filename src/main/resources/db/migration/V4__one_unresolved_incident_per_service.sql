DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM incidents
        WHERE status IN ('OPEN', 'ACKNOWLEDGED', 'WORKING')
        GROUP BY service_id
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Multiple unresolved incidents exist for at least one monitored service. Review and reconcile their histories before retrying this migration.';
    END IF;
END
$$;

CREATE UNIQUE INDEX incidents_one_unresolved_per_service_uidx
    ON incidents (service_id)
    WHERE status IN ('OPEN', 'ACKNOWLEDGED', 'WORKING');
