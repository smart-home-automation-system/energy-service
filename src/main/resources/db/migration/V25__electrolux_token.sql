-- The tokens of the Electrolux Group Developer API (HAS-563, epic HAS-520): the oven is read from that cloud during the
-- load shedding. Every refresh returns a new access / refresh pair and the refresh token used is dead, so the new pair is
-- stored here before it is used - a secret alone would hold a dead token after the first refresh. One row, written by the
-- service once its first refresh succeeded (the first refresh token comes from the secret energy while the table is
-- empty): refresh_token, access_token, expires_at - when the access token lapses, refreshed_at - the last refresh, so
-- that the refresh token is used once a day and does not lapse between outages
CREATE TABLE electrolux_token
(
    id            INTEGER PRIMARY KEY CHECK (id = 1),
    refresh_token TEXT      NOT NULL,
    access_token  TEXT      NOT NULL,
    expires_at    TIMESTAMP NOT NULL,
    refreshed_at  TIMESTAMP NOT NULL
);
