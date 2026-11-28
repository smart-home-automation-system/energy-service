-- The plugs cut during the load shedding (HAS-524, epic HAS-520). shedding_plug - one row a plug of the manifest, the state
-- the service holds it in: so that a restart during an outage still knows which plug it cut and switches it back on after
-- the end. shedding_plug_command - every command sent to a plug and its outcome
CREATE TABLE shedding_plug
(
    name       VARCHAR(50) PRIMARY KEY,
    state      VARCHAR(16) NOT NULL CHECK (state IN ('none', 'off before', 'waiting', 'cutting', 'cut', 'by hand')),
    changed_at TIMESTAMP   NOT NULL
);

CREATE TABLE shedding_plug_command
(
    id      BIGSERIAL PRIMARY KEY,
    sent_at TIMESTAMP   NOT NULL,
    plug    VARCHAR(50) NOT NULL,
    command VARCHAR(8)  NOT NULL CHECK (command IN ('off', 'on')),
    outcome VARCHAR(8)  NOT NULL CHECK (outcome IN ('taken', 'failed')),
    failure VARCHAR(200),
    CHECK ((outcome = 'failed') = (failure IS NOT NULL))
);

CREATE INDEX shedding_plug_command_sent_at ON shedding_plug_command (sent_at);
