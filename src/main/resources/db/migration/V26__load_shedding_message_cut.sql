-- A load cut after its work (HAS-567, epic HAS-520): a plug told as still at work in the episode and cut once its work
-- finished is told once more, as cut - the event takes its wire name. No rollback below the release that brought it
-- while a cut row is in the latest episode: the older ToldEpisode refuses a row it does not know and tells nothing more
ALTER TABLE load_shedding_message
    DROP CONSTRAINT load_shedding_message_event_check;

ALTER TABLE load_shedding_message
    ADD CONSTRAINT load_shedding_message_event_check CHECK (event IN ('started', 'running', 'cut', 'over'));
