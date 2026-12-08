-- The top-up of the battery to its reserve (HAS-586): the service charges the battery from the grid to the level of the
-- reserve once it stayed below it - a run of its own source. No rollback below the release that brought it while a
-- reserve run is stored: the older ChargeRunReply passes the source through, but no older code starts or knows one
ALTER TABLE battery_charge_run
    DROP CONSTRAINT battery_charge_run_source_check;

ALTER TABLE battery_charge_run
    ADD CONSTRAINT battery_charge_run_source_check CHECK (source IN ('dashboard', 'automation', 'reserve'));
