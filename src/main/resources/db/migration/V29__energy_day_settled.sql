-- The grid of a day as Tauron settles it (HAS-612): Tauron balances the energy taken and given within every hour
-- ("bilansowanie miedzyfazowe") and only the net of the hour counts. settled_imported - the sum over the hours of the day
-- of max(imported - exported, 0), settled_exported - of max(exported - imported, 0), kWh, from the counters of the grid
-- meter at the hour boundaries; an hour without a reading at either end is netted together with the next known one.
-- Written by the closing of a day like every other column, never changed after. NULL - not established, never 0.
ALTER TABLE energy_day
    ADD COLUMN settled_imported DOUBLE PRECISION;

ALTER TABLE energy_day
    ADD COLUMN settled_exported DOUBLE PRECISION;

-- The days closed before this migration (owner, 2026-12-10: November and December 2026 settled by their hours, every
-- closed day so): the rule of GridHoursRepository and HourlyBalance in one statement - the last reading with both
-- counters before the midnight of the day, then the last reading of each hour of the day; the nets of the consecutive
-- points summed, rounded to 2 decimals. A day without a reading before its midnight or without one in it stays NULL and
-- is settled by its imported / exported. Pinned by EnergyDaySettledMigrationTest
WITH points AS (
    SELECT d.day, NULL::timestamp AS hour, b.imported, b.exported
    FROM energy_day d
    CROSS JOIN LATERAL (
        SELECT import_energy::numeric AS imported, export_energy::numeric AS exported
        FROM grid_reading
        WHERE measured_at < d.day
          AND import_energy IS NOT NULL
          AND export_energy IS NOT NULL
        ORDER BY measured_at DESC
        LIMIT 1) b
    UNION ALL
    SELECT d.day, h.hour, h.imported, h.exported
    FROM energy_day d
    CROSS JOIN LATERAL (
        SELECT DISTINCT ON (date_trunc('hour', measured_at)) date_trunc('hour', measured_at) AS hour,
               import_energy::numeric AS imported, export_energy::numeric AS exported
        FROM grid_reading
        WHERE measured_at >= d.day
          AND measured_at < d.day + 1
          AND import_energy IS NOT NULL
          AND export_energy IS NOT NULL
        ORDER BY date_trunc('hour', measured_at), measured_at DESC) h
),
nets AS (
    SELECT day, hour,
           (imported - lag(imported) OVER boundaries) - (exported - lag(exported) OVER boundaries) AS net
    FROM points
    WINDOW boundaries AS (PARTITION BY day ORDER BY hour NULLS FIRST)
),
settled AS (
    SELECT day, round(sum(greatest(net, 0)), 2) AS imported, round(sum(greatest(-net, 0)), 2) AS exported
    FROM nets
    WHERE hour IS NOT NULL
    GROUP BY day
    -- the first hour has no point before it when the day has no reading before its midnight
    HAVING bool_and(net IS NOT NULL)
)
UPDATE energy_day
SET settled_imported = settled.imported,
    settled_exported = settled.exported
FROM settled
WHERE energy_day.day = settled.day;
