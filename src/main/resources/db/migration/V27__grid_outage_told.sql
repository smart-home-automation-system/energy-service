-- What of an outage of the grid the broker confirmed (HAS-569): loss_told - the alert of the loss, end_told - the info
-- of the return. A live row opens with neither and closes with its return not told; a notice not confirmed is tried
-- again with the next pass, and after a restart from these columns (the open row, or the latest live row once closed).
-- TRUE by default: the rows stored before and the rows of an older version count as told
ALTER TABLE grid_outage
    ADD COLUMN loss_told BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN end_told  BOOLEAN NOT NULL DEFAULT TRUE;
