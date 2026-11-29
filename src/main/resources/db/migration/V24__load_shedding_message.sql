-- The messages of the load shedding told to the household (HAS-525, epic HAS-520): one row a message the broker confirmed,
-- by the start of its episode - so that a restart repeats none of them. started - the load shedding began, with the loads
-- cut; running - loads still at work, each told once an episode; over - the grid back, with the loads switched on again.
-- devices - the names of the plugs, one a line, empty when none
CREATE TABLE load_shedding_message
(
    id                 BIGSERIAL PRIMARY KEY,
    episode_started_at TIMESTAMP   NOT NULL,
    event              VARCHAR(16) NOT NULL CHECK (event IN ('started', 'running', 'over')),
    devices            TEXT        NOT NULL,
    told_at            TIMESTAMP   NOT NULL
);

CREATE INDEX load_shedding_message_episode ON load_shedding_message (episode_started_at);
