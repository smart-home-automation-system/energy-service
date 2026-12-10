# energy-service

[![CI](https://github.com/smart-home-automation-system/energy-service/actions/workflows/CI.yml/badge.svg)](https://github.com/smart-home-automation-system/energy-service/actions/workflows/CI.yml)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_energy-service&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_energy-service)
[![Vulnerabilities](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_energy-service&metric=vulnerabilities)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_energy-service)

![GitHub Release Date - Published_At](https://img.shields.io/github/release-date/smart-home-automation-system/energy-service?style=plastic)
![GitHub Release](https://img.shields.io/github/v/release/smart-home-automation-system/energy-service?style=plastic)

---

![GitHub top language](https://img.shields.io/github/languages/top/smart-home-automation-system/energy-service?style=plastic)
![Java](https://img.shields.io/badge/java-21-yellow?style=plastic)
![SpringBoot](https://img.shields.io/badge/SpringBoot-4.2.0-blue?style=plastic)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_energy-service&metric=coverage)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_energy-service)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_energy-service&metric=ncloc)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_energy-service)

![GitHub issues](https://img.shields.io/github/issues/smart-home-automation-system/energy-service?style=plastic)
![GitHub contributors](https://img.shields.io/github/contributors/smart-home-automation-system/energy-service?style=plastic)
![GitHub pull requests](https://img.shields.io/github/issues-pr-raw/smart-home-automation-system/energy-service?style=plastic)

![GitHub last commit](https://img.shields.io/github/last-commit/smart-home-automation-system/energy-service?style=plastic)
![GitHub commit activity](https://img.shields.io/github/commit-activity/m/smart-home-automation-system/energy-service?style=plastic)

---


# Description

The energy of the house (epic HAS-324): the grid meter (a Shelly Pro 3EM), the two inverters -
SOLAX X3-NEO-8K-LV with its 26.5 kWh battery and SOFAR HYD 5KTL-3PH - and the SolaX cloud. The
service will read them, keep the history and the balance of the grid (net-metering, in kWh),
alarm on a lost source, an overloaded phase or a lost grid, and charge the battery before a
planned outage of Tauron.

**Today it reads the grid meter and both inverters and watches the grid** on top of the scaffold of HAS-325:

- the Shelly Pro 3EM at the grid entry over MQTT and its RPC, a snapshot a minute in `grid_reading`,
  `GET /home/energy/grid` (HAS-327) - with the currents and the frequency since HAS-506, for their history;
- the SOLAX inverter and its battery over the local API of its dongle every 15 s - the inverter from the
  device registry (kind `inverter`, HAS-326), a snapshot a minute in `inverter_reading` and
  `battery_reading`, `GET /home/energy/inverters` and `/battery` (HAS-328); the layout of the answer (type 33, in no
  public library) is established on answers compared with SolaxCloud by night and by day;
- **the outages of the grid** as the SOLAX sees them (HAS-334): the loss, the hourly reminders, a low battery and
  the return told on Discord - the loss, the low battery and the return also by SMS to the administrators of the
  household - stored in `grid_outage`, `GET /home/energy/outages` and the grid in `/status`; an outage the house and
  the service were down through seen after the fact from the uptime of the grid meter (HAS-505), stored as `inferred`;
- **the sources watched** (HAS-332): the SOLAX dongle and the grid meter silent, a phase of the meter overloaded -
  told on Discord, stored in `source_alert`;
- **the SolaX cloud** (HAS-329): the backup of the dongle - the SOLAX and its battery from the SolaX Developer Platform
  every 5 min, served while the dongle is stale - and the alarms of the inverter every 15 min, told on Discord;
- **the SOFAR** (HAS-330): from the Solarman Open API every 5 min (the logger has no local path), a snapshot in
  `inverter_reading`, `GET /home/energy/inverters/sofar` and `sofar` in `/status`; its faults told on Discord;
- **the planned outages of Tauron** (HAS-337): the announcements of Tauron Dystrybucja for the address of the house read
  every hour for 30 days ahead from its public API, stored in `planned_outage`, `GET /home/energy/outages/planned`; a
  planned outage of the street of the house told by SMS, reminded by SMS the day before at 18:00 and 2 h before it starts; an outage Tauron announces twice under two ids
  is stored and told as one (HAS-477);
- **the charge of the battery from the grid on demand** (HAS-336): `POST /home/energy/battery/charge` sets the Self Use
  work mode of the SOLAX through the SolaX cloud - the grid allowed up to the target in a window - follows the command,
  ends the run at its target or the end of its window and sets the Self Use the owner runs back; stored in
  `battery_charge_run`, told on Discord;
- **the battery reserve** (HAS-494): `PUT /home/energy/battery/reserve` holds a part of the SOLAX battery for a grid
  outage - the Back Up work mode of the inverter with its floor and the grid charge limit at the level (the floor of Self
  Use is not taken through the API), without a charge window since HAS-586 (the all-day window kept the battery full
  while the house took from the grid), so the panels charge it above the reserve and the house uses it back down to it;
  below the reserve it is used only in EPS (down to the EPS Min SOC of the inverter, not written by the service). Since
  HAS-586 the service tops it up itself: the battery below the level less 5 % for 10 minutes with the grid present (not
  in an outage, not on a generator, no charge going on, the write of the reserve taken, the floor of the inverter not
  told) is charged from the grid to the level - a charge of source `reserve`, told on Discord, its end setting the
  reserve back; a top-up that did not reach the reserve (failed, cancelled, its window over) or was refused waits 30 minutes. Off by default, optionally until a
  time; the end of every charge sets it back, a write not taken is told on Discord and tried again every 10 minutes; since HAS-518 the work mode and
  the Back Up Min SoC and Charge Battery To the inverter really has are read from its dongle (`optType=ReadSetData`, every
  5 minutes and 20 s after a write of the service) and answered beside the reserve - the write sets Charge Battery To
  only and the inverter never raises its Min SoC by itself, so a reserve the inverter does not hold (another work mode,
  a Min SoC below the level, or - since HAS-586 - a charge window on) for 10 minutes is a warning on Discord naming both numbers, reminded hourly, an info once
  the owner set the Min SoC by hand; since HAS-495 the battery itself below the level less 5 % and not charging for 30
  minutes is a warning on Discord too, reminded hourly, an info once it is back - not judged in an outage of the grid,
  during a charge, with a write of the reserve not taken or while the floor of the inverter is already told;
- **the load shedding during an outage of the grid** (HAS-523, epic HAS-520): the state the plugs, the household
  messages, the air conditioners and the dashboard follow - on at once once the SOLAX shows the grid lost, over once the
  grid is back without a break for 10 minutes (counted anew after every loss) or the switch of the energy page is turned
  off (on by default); episodes in `load_shedding`, the state in `/status`, continued across a restart;
- **the plugs of the load shedding** (HAS-524): while it lasts the kettle, the iron, the sauna preheat and the sanctum
  heater are cut at once, the coffee machine, the Thermomix, the washing machine, the dryer and the dishwasher once their
  draw stayed below 5 W for their idle time (the end of their work - the coffee machine, the Thermomix and the dryer
  5 min, the dishwasher 10 min, the washing machine 15 min; the Thermomix 5 min since HAS-581, the owner's decision of
  2026-12-03); after it every plug the service cut is switched back on - a plug off at the
  start, or switched by hand meanwhile, is left; a plug that came back on by its own power-on (a power loss of the house
  restarted it - HAS-568) is cut again, or switched off again when it was off at the start. Their states in `shedding_plug` (a restart during an outage still gives
  back what it cut), every command in `shedding_plug_command`, all of it in `GET /shedding`;
- **the household told of the load shedding** (HAS-525): the start once the plugs were first decided (the plugs cut), the
  loads still at work (each plug once an episode) and the end once the plugs were given back or 5 minutes after it (the
  plugs switched on again) - the household category, worded by notification-service, the subject the SOLAX; an end by the
  switch with the grid still lost is not told; what was told in `load_shedding_message`, so a restart repeats nothing;
- **the oven during the load shedding** (HAS-563): the oven has no plug - it is read from the Electrolux Group Developer
  API once a minute while the load shedding lasts (`working`, `idle` or `unknown`, in `GET /shedding`) and **never
  stopped**; the rotating tokens of the cloud stored in `electrolux_token` before they are used (a restart keeps them), a
  refused token one alert on Discord; since HAS-564 a working oven is one more load at work of the household message
  (`OVEN`), once an episode - with the start when it works then, never for `idle` or `unknown`;
- **a working load cut after its work** (HAS-567): a plug told as still at work and then cut by the service (the off
  confirmed) is told once more, as cut - the plugs cut in one pass in one message, each once an episode; never a plug cut
  at once, one switched by hand, nor anything after the end (worded by notification-service >= 0.19.0 on Discord);
- **the grid frequency off its band** (HAS-503): the grid meter outside 49.8 - 50.2 Hz for 2 minutes is an alert on
  Discord naming the likely cause - a generator of Tauron during its outage going on now - with a reminder every hour and
  an info when it is back; the inverters do not connect to such a grid, so the automatic charge waits;
- **the automatic charge before a planned outage** (HAS-338), behind a switch off by default: for the next planned outage
  of the street the start is computed every minute from the SOC, the target, the charge power and the margin, and with the
  switch on the charge starts then, until the outage starts, told by SMS; a run that failed is tried again after 5 min,
  at most three runs an outage, its first failure and the give-up texted (HAS-478); the panel skips an outage or cancels
  the charge (which skips its outage and is never tried again);
- **the daily energy summary** (HAS-339): at 21:30 of the house one info on Discord - the production of each inverter and
  the hour with the most of it, the house load and its self-consumption, the grid imported and exported, the battery
  charged, discharged and its SOC now, and the month so far as the settlement counts it (the export credited at the
  ratio of the agreement, what the storage covered of the import, what was bought and what the storage still holds, in
  kWh - HAS-562); a value not known is said so, and a source silent for most of the day is said instead of its numbers.
- **the irradiance forecast of the panels** (HAS-371, the first step of the production forecast of HAS-370): every hour
  the seven-day hourly forecast of [Open-Meteo](https://open-meteo.com) (no key, non-commercial use) for each plane of
  panels - the irradiance on the plane, on the ground, the cloud cover, the temperature and the snowfall - stored in
  `pv_forecast` (V13) by the hour it covers; an hour keeps the forecast made before it started.
- **will the solar work in the coming days** (HAS-372): `GET /forecast` turns the stored forecast into kWh per inverter
  and day (the peak power x the irradiance / 1000 x the performance ratio of the inverter), judges each of the seven days
  against the mean house load of the last week (none / poor / fair / good) and names the day the sun comes back. The
  ratio starts at 0.8 and is calibrated every hour on the closed days of the last 28 with a production and a whole day of
  forecast (`pv_forecast_day`, V14): what the inverter produced over what the forecast gave, clamped 0.3 - 1.0, from five
  days on (`pv_forecast_calibration`).
- **the meter of the operator** (HAS-340): the eLicznik portal of Tauron Dystrybucja has no official API, so the service
  logs in to its pages as the owner (the login of Tauron, Keycloak) - once every morning at 10:00 (06:00 until HAS-422 - the portal had not served the day before by then) and only when a day of
  the last seven is not stored: the hourly import and export of the meter (`elicznik_hour`, V15 - the 25 hours of the
  night the clocks go back and the 23 of the night they go forward kept as the portal answers them) and its registers at
  the end of a day (`elicznik_meter`); a day the portal does not serve whole yet, or a register it has not read yet
  (answered without success and with an empty list), is asked again the next morning - never a failure. A day
  apart from the 3EM by more than 5 % is a WARN; failed mornings for three days are an alert ("the portal changed or the
  password expired"). `GET /home/energy/elicznik`, the operator's day in `/days` and its settlement in `/months`.

**The outages of the grid** - only the inverter knows the grid: the Pro 3EM goes dark with an empty battery, and the
cluster runs in the house.

- **Lost** after two reads of the SOLAX in a row (15 s apart) with the run mode EPS check / EPS, or no voltage
  (below 100 V) on any phase at the grid connection point; **back** after two reads with all three phases at 100 V or
  more outside EPS - in any run mode: with the battery empty the SOLAX answers a run mode outside its list (21).
  One or two phases down decide nothing. The outage starts and ends at the first of the two reads.
- An alert at the loss with the time, the state of charge and the time left at the power the battery gives
  (down to the 10 % the SOLAX stops the EPS at); a reminder every hour (`energy.outage.reminder-every`); one alert
  more when the battery falls below `energy.outage.low-soc` (20 %); an info at the return with the length. The
  loss, the low battery and the return are marked for an SMS (`publishAlertSms` / `publishInfoSms` of
  `cholewa-commons` 1.13.0), the reminder is Discord only. The alert does not wait for the database (a managed
  one, outside the house): a row it does not take is stored with a later pass. One alert of a low battery an outage,
  none when it was low when the loss was told.
- **Told only once the broker confirmed it** (HAS-569): a notice the broker did not take - the loss, the low battery,
  a reminder or the return - is not marked as told and is sent again with the next pass (every 15 s, each attempt cut
  off after 5 s), worded with the reading then: one attempt a pass while the broker is down, one message once it is
  back. The low battery and the reminders wait for the loss to be told; the reminders count from it. What was told is
  in `grid_outage` (`loss_told`, `end_told` - V27), so a restart in between still tells it.
- **A restart during an outage keeps its row**: the open outage is read from the database before anything is
  decided, and the reads of the SOLAX close it when the grid is back.
- **The limit**: with the battery empty, or the inverter off, the service is down with the house - an outage is
  told live only while the inverter runs. **An outage it was down through is seen after the fact** (HAS-505): the Pro
  3EM loses its power with the grid, so every minute its uptime (`sys` of `Shelly.GetStatus`) is compared with the time
  it was last seen (`meter_uptime`) - a start after it with the reset reason power-on is stored as `inferred`, between
  those two times as bounds and without a state of charge, and told once on Discord (no SMS); a restart of the meter
  itself (another reset reason) or one without a reset reason stores nothing, and nothing is stored over an outage the
  live watch stored or holds. After a start the grid is not known (`null`) until two reads agree, and it is
  not known while the SOLAX is stale (a stored outage stays `lost`); a restart while the database cannot be read
  decides nothing until it can.

**The sources watched** (HAS-332) - the pattern of blinds and light, judged every minute by whole passes:

- **Silent**: the SOLAX dongle when its reader failed and it answered nothing for `energy.availability.solax-silent-after`
  (PT5M); the grid meter when its last read over RPC failed and no message nor read came for
  `energy.availability.meter-silent-after` (PT5M) - the broker alone going down is no silence of the meter, the
  reconciliation still reads it every 5 min. A source never heard since the start counts from the start. One alert a pass
  naming every silent source, a reminder every `energy.availability.reminder-every` (PT1H), an info at its return - only
  once it answers again (HAS-296). An alert that did not get through is tried again with every pass; the return names
  one that never did. The SolaX cloud read is not the dongle; the SOFAR is watched for its faults only (below).
- **Overload**: a phase current of the grid meter above `energy.grid.phase-current-warn` (22 A; the main fuses are
  3 x 25 A, the board of the inverter 20 A a phase) in every pass for `energy.grid.overload-after` (PT3M) is a
  warning (the level `warn`) naming the phase and the current, once an episode; below for as long, an info ends it.
  Only a reading of the meter not older than `energy.meter.stale-after` counts - a stale one starts the count anew.
- The episodes are kept in `source_alert` (open and closed), so a restart neither repeats an alert nor forgets a
  return; the alert does not wait for the database - a row it does not take is stored with a later pass.

**The SolaX cloud** (HAS-329) - the SolaX Developer Platform with the application of the owner:

- **The token**: OAuth2 client credentials, held in memory, taken anew a day before it expires (30 days) and once when a
  call says it is invalid. Every answer is HTTP 200 with a `code`: 10000 is the success; a failure is logged with its
  code alone, never the body - an invalid-token answer quotes the token back, and Logbook masks it (`LogbookConfig`,
  the default filters of the token and the secret kept).
- **The backup of the dongle**: the inverter and its battery read every `energy.solax.cloud.interval` (PT5M) - the
  battery is asked by the serial of the inverter (`requestSnType=1`; by its own serial the cloud answers "no
  permission"). While the dongle is stale, `/inverters/solax` and `/battery` answer the cloud with `source: cloud` and
  the time of the plant as `measuredAt`, when it is of the same inverter and battery and not older than
  `energy.solax.cloud.stale-after` (PT15M); the run mode, the grid power and the energy charged / discharged today are
  left out there (not established in the cloud). Verified against the dongle on 2026-11-01 within one refresh.
- **The alarms of the inverter** every `energy.solax.cloud.alarm-interval` (PT15M): a new ongoing alarm is an alert
  naming its name, error code, type and level, one the cloud no longer lists an info; kept in `source_alert` (kind
  `alarm`) once told, so a restart neither repeats nor forgets one. The error codes of
  `energy.solax.cloud.ignored-alarm-codes` are never told: 17 "Bat Power Low" comes with the battery at its floor,
  almost every day (owner, 2026-11-01).
- **Prepared for the charge task**: the work mode and the result of a command (`setSelfUse`, `requestStatus`) - no
  write is sent by this service yet; the fields of the body are the charge task's to verify.

**The SOFAR** (HAS-330) - the Solarman Open API with the application Solarman granted the owner (the logger runs its
MQTT firmware, tcp/8899 is closed - there is no local path):

- **The token**: `POST /account/v1.0/token?appId=` with the app secret, the e-mail of the account and the lowercase
  SHA-256 of its password; a personal token is enough. Held in memory, taken anew a day before it expires (60 days) and
  once when a call says it is invalid (code 2101019). Every answer is HTTP 200 with `success`; a failure is logged with
  its code alone. Logbook masks the secret, the account, the password, the tokens, the uid and the appId.
- **The reading**: `device/v1.0/currentData` for the serial of the registry every `energy.sofar.cloud.interval` (PT5M;
  the logger uploads every 5 min) - the panels together and per string, the AC side per phase, the frequency, the state
  of the inverter and its faults **in the words of the cloud**, the temperature of the power module, the production
  today and in total; `measuredAt` is the time the logger collected it. Stale once collected longer ago than
  `energy.sofar.cloud.stale-after` (PT15M) or after a failed read. Verified against the cloud on 2026-11-02.
- **The faults**: decided after every fresh reading - a new fault is an alert naming its words, one the reading no
  longer has an info; kept in `source_alert` (source `sofar`, kind `alarm`) once told. The inverter's own grid counters
  are not read - the balance of the house is the Pro 3EM's.

**The balance, the history and the days** (HAS-331):

- **The sign convention of the house** (pinned by `MetricTest`, `FlowsServiceTest`): every power is W; the grid is
  positive while the house takes from it, negative while it returns; the battery is positive while it charges,
  negative while it discharges; the PV powers are never negative. House load = PV of both inverters + grid - battery.
- **Now** (`/flows`): from what `/grid`, `/inverters` and `/battery` answer - an input is known when it has a value and is
  not stale, and what depends on an input not known is left out, never 0. The day so far: the daily counters of the
  inverters and the battery, the counters of the grid meter now minus at midnight (read from `grid_reading`, held for the
  day from five minutes after midnight).
- **The history** (`/history`): the rules of the hot-water and weather history (`HistoryRange`, a copy - the fourth, by
  the owner's choice) - buckets of 5 min, 30 min or 2 h by the length of the range, at most 31 days, avg/min/max per
  bucket. A row is stored only after a change: a bucket without a point is a value that did not change. The sums
  (`pv-power`, `house-load`) carry each part from its last reading and have the average only. A sum is one query of all its parts;
  one query at a time (the pool has 2), a month in about 0.15 s on the rehearsal.
- **The days** (`energy_day`, V8): closed from 00:15 of the next day (a pass every hour, the days a downtime missed after
  it, at most 31 days back) and never changed - the production of each inverter and the battery energies from their daily
  counters (the highest value after 00:30 - the inverter resets them by its own clock), imported / exported from the
  counters of the grid meter at both midnights (not known on the first day of the service), the house load,
  self-consumption, grid share, and the cross-check of the SolaX cloud (the yield of the SOLAX, the energy of its meter)
  when it was read that day - in memory, lost by a restart. **The grid balanced hour by hour** (HAS-612, V29): Tauron
  nets the energy taken and given within every hour and settles only the net of each hour, so a day also stores
  `settled_imported` / `settled_exported` - the nets of its hours from the counters of the grid meter at the hour
  boundaries; V29 settled the days closed before it the same way.
- **The settlement** (`/months`): net-metering, the Polish "system opustów", never money - an exported kWh credited at
  `energy.settlement.ratio` (0.7) - the exports and imports balanced hour by hour (HAS-612; a day closed without its
  hours by its counters) -, the credit of a month usable in it and the eleven after, the imports drawn from the
  oldest credit first, the rest bought; by whole months from the first closed day - the house's estimate, not the
  invoice. The billing year starts in `energy.settlement.period-start` (September). **The opening balance**
  (`energy.settlement.opening`, HAS-562): the storage an invoice of Tauron states - the last month that invoice settled
  (`as-of`) and the credit left of each month (`lots`, kWh). The months after `as-of` are settled from it, on the side
  of the 3EM and of the eLicznik alike; the month `as-of` answers only `stored`, the months before it no settlement.
  Set from the invoices of 2026: 571 kWh on 2026-10-31 (188 of August, 290 of September, 93 of October). After a later
  invoice the storage it states may be compared with `stored` of its month - and taken as the new opening when the two
  drift apart (Tauron balances by the hour and rounds to whole kWh). A new opening hides the settlement of the months
  up to its `as-of` - they answer no `credited`, `drawn` or `bought` any more.
- **The retention**: every night at 03:20 the readings older than `energy.history.retention` (730 days) are deleted in
  batches of 5000, never the latest row of a table or an inverter; the days are kept forever. The forecast of
  `pv_forecast` is kept 60 days; its calibrated days (`pv_forecast_day`) forever.

**The inverter that does not produce in the sun** (HAS-333): every minute the sun above the horizon (sunrise to sunset
at the house - the civil dawn and dusk outside), the illuminance of the weather station (`GET /home/weather/current` of
weather-service - the station has no solar radiation, the illuminance is its one metric of the sun) and both inverters as
`/inverters` answers them. The sun shines at `energy.production.illuminance-threshold` (20 000 lx) or above; an inverter
giving less than `energy.production.min-power` (100 W) while it does, for `energy.production.silence` (PT15M), is an
alert naming it, the power and the illuminance - a reminder every hour while still low in the sun, an info when it
produces again; kept in `source_alert` (kind `production`, V9). Never judged: a station not known or stale, a stale
inverter (the availability alert covers it), the SOLAX in EPS (the outage alert covers it).

**The grid frequency off its band** (HAS-503): every 30 s the frequency of the grid meter (the phase furthest from
50 Hz, while its reading is fresh) outside `energy.frequency.low` / `high` (49.8 / 50.2 Hz) for `off-after` (PT2M) is an
alert on the technical channel - the frequency, the voltages, the SOLAX as the second witness and the likely cause: the
outages of Tauron going on now (a generator of Tauron; on 2026-11-24 one fed the house at 51.0 Hz for a day and both
inverters refused to connect), or a generator or a fault with none announced. A reminder every hour, an info with the
range seen once it is back inside the band for `back-after` (PT5M); kept in `source_alert` (kind `frequency`, source
`meter`, V17). The automatic charge before an outage waits while the frequency is off; `/status` answers it in `grid`.

# Run locally

- Build: `mvn verify` (JDK 21) - **needs a Docker** since HAS-331: `HistoryRepositoryTest` runs the PostgreSQL-only SQL
  of the history, the days and the retention in Testcontainers (it fails without a Docker, it is not skipped).
- Ports: local profile `6014` (management `8014`); in the deployed `home` profile the service
  listens on `6200` and Actuator on `8200` like every service in the cluster. The ingress routes
  only 6200, so Actuator is reachable inside the cluster only - where the Kubernetes probes hit
  `/actuator/health/{readiness,liveness}` and Prometheus scrapes `/actuator/prometheus`.
- **The database**: own database `home-automation-energy`, `database.pool.max-size: 2` - this
  service's share of the 47 connections of the managed database (20 allotted with it). The
  connection properties (`database-host`, `database-port`, `database-name`, `database-user`,
  `database-password`) are bound to the `database.*` prefix of `cholewa-commons`; Flyway derives
  its JDBC URL from them (`--flyway-url=...` overrides). **`database-password` is mandatory**: the
  service refuses to start without it (`cholewa.required-properties`). Flyway runs in `home` /
  `local` and is off under `test`. **A local run with the real values is the production database.**
- **The broker**: `/device` as the user `device` (`rabbitmq-password`, mandatory), the queue
  `device.prod.energy` (`device.dev.energy` under `local`, broker on `localhost`). Without a broker the
  service starts all the same and reads the meter over its RPC.
- **The grid meter**: `meter-device-id` (its MQTT id, `shellypro3em-<mac>`) and `meter-address` (where its
  RPC answers) - both mandatory, from the manifest; `energy.meter.stale-after` (PT2M).
- **The inverters**: read from the device registry of `database-service` (`internal.service.database`,
  `http://localhost:6005` under `local`). The SOLAX is asked at the address and with the registration number
  of its dongle from there; `energy.solax.interval` (PT15S, 10 - 60 s), `energy.solax.stale-after` (PT1M),
  `energy.solax.battery-capacity` (26.5 kWh, the usable capacity of the battery).
- **The notifications** (HAS-334): a second connection to the same broker, `/notification` as the user
  `notification` (`notification-rabbitmq-password`, mandatory), the exchange `notification` with `env` `prod`
  (`dev` under `local`). `energy.outage.low-soc` (20 %, 11 - 99) and `energy.outage.reminder-every` (PT1H,
  10 min - 24 h).
- **The sources watched** (HAS-332): `energy.availability.solax-silent-after` and `meter-silent-after` (PT5M, 1 min -
  24 h), `energy.availability.reminder-every` (PT1H, 10 min - 24 h), `energy.grid.phase-current-warn` (22 A, 1 - 63) and
  `energy.grid.overload-after` (PT3M, 1 - 60 min). To try the overload warning locally, lower the threshold below the
  current of the house (`--energy.grid.phase-current-warn=1`).
- **The SolaX cloud** (HAS-329): `solax-client-id` and `solax-client-secret` (the application of the owner, the secret
  `energy`) and `solax-plant-id` (the plant, from the manifest) - mandatory; `energy.solax.cloud.base-url`
  (`https://openapi-eu.solaxcloud.com`), `interval` (PT5M), `alarm-interval` (PT15M), `stale-after` (PT15M), each 5 - 60
  min. The battery serial is the registry's (`batterySerialNumber` of the inverter binding).
- **The SOFAR** (HAS-330): `solarman-app-id`, `solarman-app-secret`, `solarman-email` and `solarman-password-sha256` (the
  lowercase SHA-256 of the password of the account; the secret `energy`) - mandatory; `energy.sofar.cloud.base-url`
  (`https://globalapi.solarmanpv.com`), `interval` (PT5M, 1 - 60 min), `stale-after` (PT15M, 5 - 60 min). The serial
  of the inverter is the registry's (`serialNumber` of the inverter binding, brand `sofar`).
- **The history and the days** (HAS-331): `energy.history.retention` (730d; a bare number is days, 31 - 3650 days),
  `energy.settlement.ratio` (0.7, above 0 to 1) and `energy.settlement.period-start` (9, 1 - 12);
  `energy.settlement.opening` (HAS-562, optional): `as-of` (a month, `"2026-10"`) and `lots` (`month`, `kwh` above 0 -
  different months, none after `as-of`, none twelve months or more before it).
- **The production watch** (HAS-333): `location-latitude` / `location-longitude` (the house, from the manifest - mandatory,
  the values of blinds-service and light-service), `internal.service.weather` (`http://localhost:6010` under `local`),
  `energy.production.silence` (PT15M, 5 min - 2 h), `illuminance-threshold` (20 000 lx), `min-power` (100 W),
  `reminder-every` (PT1H).
- **The grid frequency** (HAS-503): `energy.frequency.low` / `high` (49.8 / 50.2 Hz; 45 - 49.99 and 50.01 - 55),
  `off-after` (PT2M) and `back-after` (PT5M, both 1 min - 1 h), `reminder-every` (PT1H).
- **The charge of the battery** (HAS-336): `energy.charge.power-kw` (5, 1 - 10 - the estimate of the window), `margin`
  (PT1H, up to 3 h), `longest` (PT23H, the longest window - the windows of the inverter are times of a day),
  `delivery-timeout` (PT2M), `charging-above-watts` (1000 - a charge counts as carried out once the battery charges and the grid imports at this power: the SolaX cloud refuses the result of a command), `baseline` - the Self Use set back after a run: `min-soc` 10, `charge-from-grid` true,
  `charge-upper-soc` 10, `discharge-start` 00:00, `discharge-end` 23:59 (the settings of the owner, read in SolaxCloud on
  2026-11-03). The commands use the credentials of the SolaX cloud above. The top-up to the reserve (HAS-586):
  `energy.charge.top-up.after` (PT10M, 1 min - 2 h - how long below the level less `energy.charge.soc.tolerance`) and
  `retry-after` (PT30M, 5 min - 6 h - after a top-up that did not reach its target or was refused); a bare number is minutes.
- **The planned outages of Tauron** (HAS-337): `tauron-city`, `tauron-street` and `tauron-house-no` - the address of the
  house as the register of Tauron names it, the street without "ul." (from the manifest - mandatory, a private fact);
  `energy.tauron.base-url` (`https://www.tauron-dystrybucja.pl`), `interval` (PT1H, 15 min - 24 h), `ahead-days` (30,
  1 - 60), `alert-after` (PT24H, 1 h - 7 days), `reminder-at` (18:00), `remind-before` (PT2H, 30 min - 6 h).
- **The daily summary** (HAS-339): `energy.summary.time` (21:30, a whole minute of the house time).
- **The eLicznik portal** (HAS-340): `elicznik-login` and `elicznik-password` - the account of the owner (the secret
  `energy`, mandatory, never logged); `elicznik-meter-id` - the point of the meter as the portal names it, three numbers
  joined by `_` (the manifest, mandatory); `energy.elicznik.fetch-cron` (`0 0 6 * * *`), `retry-days` (7, 1 - 31),
  `alert-after` (3d, 1 - 14 days, a bare number is days), `warn-above` (0.05, 0.01 - 0.5), `fetch-every` (PT1H,
  10 min - 24 h), `login-url` and `service-url` (the login of Tauron Dystrybucja and the portal).
- **The irradiance forecast** (HAS-371): the planes of the panels from the manifest - mandatory, no default, no secret:
  `pv-solax-tilt`, `pv-solax-azimuth`, `pv-solax-peak-kwp` and the same for `sofar` (tilt 0 - 90 degrees from the
  horizontal, azimuth -180 - 180 as Open-Meteo counts it, 0 south, -90 east; the peak power in kWp, above 0);
  `energy.forecast.interval` (PT1H, 15 min - 6 h, a bare number is minutes), `energy.forecast.base-url`.
- **The plugs of the load shedding** (HAS-524): their addresses from the manifest - mandatory, no default: `plug-kettle-address`,
  `plug-iron-address`, `plug-sauna-preheat-address`, `plug-sanctum-heater-address`, `plug-coffee-address`,
  `plug-thermomix-address`, `plug-washing-machine-address`, `plug-dryer-machine-address`, `plug-dishwasher-address`; the
  names, generations and rules in `energy.shedding.plugs` (`at-once`, or `when-idle` with `idle-below-watts` 0.5 - 100 and
  `idle-for` 1 - 60 min, a bare number minutes), `energy.shedding.command-again-after` (PT1M, 30 s - 10 min, a bare number
  seconds). **A local run switches the real plugs** during a load shedding.
- **The oven** (HAS-563): `electrolux-api-key` and `electrolux-refresh-token` (the API key and the first refresh token of the
  owner's account on developer.electrolux.one - secret, mandatory) and `oven-appliance-id` (mandatory);
  `energy.shedding.oven.base-url`. **A local run against the production database rotates the tokens of the pod** - the
  pod takes the stored pair again after a refusal, but a run outside the cluster is better pointed at a throwaway database.
- **The judgement of the forecast** (HAS-372): `energy.forecast.initial-performance-ratio` (0.8, 0.3 - 1.0),
  `calibration-days` (28, 7 - 90), `min-calibration-days` (5, at most `calibration-days`), `stale-after` (PT3H, 1 - 24 h),
  `bands.none-below` / `poor-below` / `fair-below` (0.10 / 0.40 / 0.80 of the house load, ascending).

# API

Under the base path `/home/energy`, routed by the gateway by path, every method.

| Method | Path | Answer |
|---|---|---|
| `GET` | `/home/energy/status` | an object (since HAS-334; a bare list of the sources before): `sources` - every source of energy in the order of the dashboard - `meter`, `solax`, `sofar`, `solaxCloud` - with `reachable`: `true`, `false`, or `null` while the service knows nothing of it (the SOLAX is the last read of its dongle, `solaxCloud` the last read of the SolaX cloud - HAS-329, `sofar` whether the last read of the Solarman cloud brought a reading collected within 15 min, its `lastReadingAt` the time the logger collected it - HAS-330), and `lastReadingAt` (house time) once a reading came; the meter is `false` after its last will on the broker. `grid` - `state` `present` or `lost` as the SOLAX sees it, `null` while not known (after a start, before two reads agree), and `since` (house time) once known; since HAS-503 `frequency` (Hz of the grid meter, the phase furthest from 50 Hz, left out while not known) and `frequencyOff` (outside 49.8 - 50.2 Hz now - a generator; `null` while not known); since HAS-518 `inverter` - the settings of the SOLAX read from its dongle: `workMode` (`self use`, `back up`, `feed-in priority`, or `other` for a mode the service does not know), `minSoc` and `chargeTo` of the Back Up mode (%, one not known left out), `readAt`, since HAS-586 `chargeWindowEnd` - the end of the forced charge window as `HH:mm`, `00:00` without one (left out while not known); the object left out while not read or read more than 15 min ago; since HAS-523 `shedding` - the load shedding: `active` (always written), `since` (house time, left out while off) and `endsAt` (while the grid is back and its 10 minutes run), the object left out after a start until it was read |
| `GET` | `/home/energy/grid` | the grid meter now: `phases` `a` / `b` / `c` (`voltage` V, `current` A, `activePower` W, `apparentPower` VA, `powerFactor`, `frequency` Hz), `totalActivePower` (W, positive while the house takes from the grid, negative while it returns), `importEnergy` / `exportEnergy` (kWh since the meter was set up), `direction` (`import`, `export`, `idle` within 20 W), `measuredAt` (house time), `stale` (no readings, older than 2 min, or the meter off the broker). What the meter did not send is left out; before the first readings only `{"stale": true}` |
| `GET` | `/home/energy/inverters` | every inverter of the device registry: `id` (`solax`, `sofar`), `registryId`, `name`, `room`, and from its last reading `runMode` (the SOLAX: `waiting`, `checking`, `normal`, `fault`, `permanent fault`, `updating`, `eps check`, `eps`, `self test`, `idle`, `standby`), `state` and `faults` (the SOFAR: its state and its faults in the words of the Solarman cloud - `Grid connected`, `[]` without a fault), `acPower` (W), `phases` `a` / `b` / `c` (`voltage`, `current`, `activePower`), `pvPower` (W of the panels together), `pv` `pv1` / `pv2` (`voltage`, `current`, `power` of each string; 0 at night), `gridPower` (W the meter of the SOLAX measures at the grid, positive while the house takes from it - the grid itself is `/grid`), `frequency`, `powerFactor`, `temperature` (°C), `dailyYield` / `totalYield` (kWh), `measuredAt`, `stale` (no reading, older than 1 min, or the last read failed), `source` (`local` - the dongle, or `cloud` - the SolaX cloud while the dongle is stale, without `runMode` and `gridPower`; `solarman-cloud` for the SOFAR, `measuredAt` the time its logger collected the reading, stale after 15 min, without `gridPower` and `powerFactor`; left out without a reading). An inverter without a reading answers its registry entry and `stale`. `503 REGISTRY_UNAVAILABLE` until the registry was read once |
| `GET` | `/home/energy/inverters/{id}` | one inverter by its brand, as above; `404 NOT_FOUND_INVERTER` for another id or a brand not registered |
| `GET` | `/home/energy/battery` | the battery of the SOLAX now: `soc` (%), `health` (SOH %), `power` (W, positive while charging, negative while discharging), `direction` (`charging`, `discharging`, `idle` within 20 W), `voltage`, `current`, `temperature`, `cycles`, `remainingKwh` (the SOC of the usable capacity), `chargedToday` / `dischargedToday` (kWh), `measuredAt`, `stale`, `source` (`local` or `cloud` as for the inverters; the cloud without `chargedToday` / `dischargedToday`). Before the first reading only `{"stale": true}` |
| `GET` | `/home/energy/outages?from=&to=` | the outages of the grid that started in `[from, to)` (house times, ISO `2026-10-01T00:00:00`), the oldest first: `startedAt`, `endedAt` (left out while it lasts), `socAtStart`, `socAtEnd`, `lowestSoc` (%; a value not known left out), `inferred` (always written - `true` for an outage seen after the fact from the uptime of the grid meter, HAS-505: its times are bounds, no SOC). `400 INVALID_RANGE` when `from` is not before `to` or they are more than 366 days apart, `400` without either |
| `GET` | `/home/energy/outages/planned` | the outages Tauron announces for the house that have not ended, the soonest first (HAS-337): `startsAt`, `endsAt` (house times), `kind` (`planned`, `unplanned` - a failure), `scope` (`street` - the announcement names the street of the house, `town` - the town alone), `description` (the words of Tauron, which streets), `firstSeenAt`, `notifiedAt` (the last notice, left out until one was published), `skipAutomation`, `id` (for the skip), `plannedChargeStart` (when the automation would start the charge - on the next planned outage of the street only, left out otherwise); `[]` without one |
| `PUT` | `/home/energy/outages/planned/{id}/skip`, `/unskip` | no automatic charge for this outage, or allowed again (HAS-338); the outage as above; `404 NOT_FOUND_PLANNED_OUTAGE` for one not announced any more |
| `GET` | `/home/energy/automation` | the settings of the automatic charge before a planned outage (HAS-338): `chargeBeforeOutage` (always written, `false` until turned on), `targetSoc`, `chargePowerKw`, `marginMinutes`, `updatedAt` (left out before the first change); since HAS-523 `loadShedding` - the switch of the load shedding during an outage of the grid (always written, `true` by default) |
| `PUT` | `/home/energy/automation` | replaces them, body JSON with every field: `chargeBeforeOutage`, `targetSoc` 10 - 100, `chargePowerKw` 1 - 8, `marginMinutes` 0 - 720; `400 INVALID_AUTOMATION` with the reason. Turning the switch off cancels no charge already running |
| `PUT` | `/home/energy/automation/shedding` | the switch of the load shedding alone (HAS-523), body JSON `{"enabled": true}` or `false`; `400 INVALID_AUTOMATION` without it; answers the settings as `GET /automation`. Turned off it ends a load shedding that lasts with the next pass of its watch (within 15 s) |
| `GET` | `/home/energy/shedding` | the load shedding and its plugs (HAS-524): `shedding` as `/status` answers it, `plugs` in the order of the list - `name`, `rule` (`at once`, `when idle`), `state` (`none`, `off before`, `waiting` - at work, cut once idle, `cutting` - an off not confirmed, `cut`, `by hand`) and `since`, `reachable` (always written, `null` before the first call), the last `power` (W) and `readAt`, `idleSince` of a waiting plug below its threshold - each left out without one; both parts left out after a start until read; since HAS-563 `oven` - `state` (`working` - a programme running, paused or waiting for its delayed start, `idle`, `unknown` - not connected, a failed call), `checkedAt` - read from the Electrolux cloud while the load shedding lasts, left out while the oven was not read in the latest episode. No call to a plug or to the cloud |
| `GET` | `/home/energy/alerts` | the alarms that last, newest first (HAS-341, the open alarms of the dashboard): `source` (`solax`, `sofar`, `meter`, `phase a` / `b` / `c`, `battery`), `kind` (`silent`, `overload`, `alarm`, `production`, `frequency` - HAS-503, `reserve` - source `solax` the floor of the inverter below the reserve, HAS-518, source `battery` the battery below it, HAS-495), `openedAt` (house time), `detail` - the name of an alarm as the inverter words it (a SOLAX alarm without its code and start), left out for the other kinds; `[]` without one |
| `POST` | `/home/energy/battery/charge?source=` | a charge of the battery from the grid (HAS-336), body JSON `{"targetSoc": 10-100, "until": "<house time>"}`, both optional (`{}` - to 100 % within the estimate: the SOC to the target at 5 kW plus an hour, at most 23 h); `source` `dashboard` (default) or `automation` (`reserve` is the top-up of the service, HAS-586 - refused here). `202` with the run as requested - the command is followed every 10 s. `400 INVALID_CHARGE`, `409 CHARGE_IN_PROGRESS` (a run open or being set back), `409 TARGET_REACHED`, `429 WRITE_TOO_SOON` (at most one write a minute), `503 INVERTER_UNAVAILABLE` (the SOC not known), `503 REGISTRY_UNAVAILABLE`, `404 NOT_FOUND_INVERTER`, `502 DEVICE_FAILED` (the cloud refused the command) |
| `DELETE` | `/home/energy/battery/charge` | the charge going on ended and the standing Self Use set back - the baseline of the owner, or the battery reserve while it holds (HAS-494); `202` with the run (`ending` while the cloud refused the baseline - tried again every minute); `404 NOT_FOUND_CHARGE`, `429 WRITE_TOO_SOON` |
| `GET` | `/home/energy/battery/charge` | `active` (always written), `run` - the charge going on or being set back, `soc` and `power` of the battery now, `minutesLeft` to the target, `plannedStart` - when the automation would start the charge before the next planned outage of the street (HAS-338, whether its switch is on or not); `{"active": false}` without one. A run: `id`, `state` (`requested`, `charging`, `ending`, `ended`, `failed`), `source` (`dashboard`, `automation`, `reserve` - HAS-586), `requestedAt`, `targetSoc`, `windowStart`, `windowEnd`, `deliveryStatus` (1 offline, 2 issuance failed, 3 issued, 4 executing, 5 failed, 6 timeout), `deliveredAt`, `socAtStart`, `socAtEnd`, `endedAt`, `endedBy` (`target`, `window`, `cancel`, `failed`), `failure` (`DEVICE_FAILED`, `INVERTER_UNAVAILABLE`), `restoredAt`, `plannedOutageId` (an automatic run, HAS-338); what is not known is left out |
| `GET` | `/home/energy/battery/reserve` | the battery reserve (HAS-494): `enabled` (always written, `false` until turned on), `level` (%), `until` (left out for a reserve that holds until switched off), `updatedAt` (left out before the first change), `writeState` - what became of the last write of the standing Self Use: `none` (never written by the service), `pending` (within a minute, or at the end of a charge going on), `sent` (the SolaX cloud took the command), `taken` (the inverter executes it), `failed` (tried again every 10 minutes), `writeAttemptedAt`; since HAS-518 `inverter` - what the inverter really has, as in `/status` (left out while not known) - and `floorBelowLevel`: `true` while the reserve holds and the Min SoC of Back Up read from the inverter is below its level (set it by hand in the SolaX application or SolaxCloud), `false` while it is not or no reserve holds, left out while the reserve holds and the Min SoC is not known; since HAS-495 `held`: `true` while the reserve holds and the battery is at its level less 5 % or above, `false` below it (also in an outage of the grid), left out without a reserve or while the state of charge is not known |
| `PUT` | `/home/energy/battery/reserve` | replaces it, body JSON `{"enabled": true, "level": 10-100 by 5, "until": "<house time>"}` - `enabled` and `level` required, `until` optional, only for a reserve switched on, after now and at most 7 days ahead; written to the inverter at once when it may be (no charge going on, at most one write a minute). `400 INVALID_RESERVE` with the reason. While the reserve holds, a charge to a target below it is `400 INVALID_CHARGE` |
| `GET` | `/home/energy/battery/charge/runs?from=&to=` | the charges requested in `[from, to)` (house times, at most 366 days), the oldest first, as above; `400 INVALID_RANGE` |
| `GET` | `/home/energy/flows` | the balance now (HAS-331): `production`, `solaxPv`, `sofarPv`, `gridPower`, `batteryPower`, `houseLoad` (W, the sign convention above); `today` - `production`, `imported`, `exported`, `charged`, `discharged`, `houseLoad` (kWh), `selfConsumption`, `gridShare` (0..1); `inputs` - `grid`, `solax`, `sofar`, `battery`, each with `measuredAt` and `stale`. What depends on an input not known is left out |
| `GET` | `/home/energy/history?metric=&from=&to=` | one metric in `[from, to)` (house times, at most 31 days) in buckets: `metric`, `from`, `to`, `bucketSeconds` (300, 1800 or 7200 by the length), `points` - `at`, `avg`, `min`, `max` (a sum the average only). Metrics: `grid-power`, `grid-import-energy`, `grid-export-energy` (the counters, kWh - max - min of a bucket is its energy), `pv-solax`, `pv-sofar`, `battery-power`, `battery-soc`, `pv-power`, `house-load`, and of the grid meter (HAS-506) `grid-voltage-a` / `-b` / `-c` (V), `grid-current-a` / `-b` / `-c` (A) and `grid-frequency` (Hz, the phase furthest from 50 Hz) - the currents and the frequency stored since 0.20.0, so their history starts with its deploy. `400 UNKNOWN_METRIC` naming the metrics there are, `400 INVALID_RANGE`, `503 REGISTRY_UNAVAILABLE` for a metric of an inverter before the registry was read |
| `GET` | `/home/energy/days?from=&to=` | the closed days of `[from, to]` (ISO dates, at most 366 days): `day`, `solaxYield`, `sofarYield`, `production`, `imported`, `exported`, `charged`, `discharged`, `houseLoad` (kWh), `selfConsumption`, `gridShare` (0..1), `cloudYield`, `cloudImported`, `cloudExported` (the SolaX cloud); since 0.34.0 `settledImported`, `settledExported` - the grid balanced hour by hour as Tauron settles it (HAS-612); a value not established left out. `400 INVALID_RANGE`; since 0.17.0 `elicznikImport`, `elicznikExport` - the same day as the meter of the operator counts it (the eLicznik portal, HAS-340), left out until the portal served the day whole |
| `GET` | `/home/energy/months?year=` | the billing year from `period-start` of `year` (2026: September 2026 - August 2027): `year`, `from`, `to` (`yyyy-MM`), `ratio`, `months` - `month`, `days` (closed), `production`, `imported`, `exported`, `houseLoad` (left out without a day), since 0.34.0 `settledImported`, `settledExported` (the closed days balanced hour by hour, left out while no day of the month is), `credited` (= `settledExported` x `ratio`), `drawn`, `bought`, `expired`, `stored` (kWh); since 0.17.0 `elicznikImported`, `elicznikExported`, `elicznikCredited`, `elicznikBalance` - the same from the days of the eLicznik portal, its hours balanced as Tauron settles them since 0.34.0 (the credit left at the end of the month), settled from its first month, left out for a month without such a day |
| `GET` | `/home/energy/elicznik?from=&to=` | the days the eLicznik portal of Tauron served whole (HAS-340, ISO dates, at most 31 days; `400 INVALID_RANGE`): `from`, `to`, `days` - `day`, `imported`, `exported` (kWh, the sums of its hours), `meterImported`, `meterExported` (the registers of the meter at its end, whole kWh, left out when not stored), `hours` - `hour` 1-24 (the hour ending at it), `repeated` (the first 02:00 - 03:00 of the night the clocks go back: 25 hours that day, 23 the night they go forward), `imported`, `exported` |
| `POST` | `/home/energy/elicznik/fetch` | the fetch of the morning by hand (HAS-340): one login to the portal for every day and register missing of the last `retry-days`, none when nothing is missing - `days`, `registers` (stored), `logins` (0 or 1); `409 FETCH_TOO_SOON` while a fetch runs or within `fetch-every` of the last login, `502 ELICZNIK_UNAVAILABLE` when the portal failed (the step named) |
| `GET` | `/home/energy/forecast` | the solar of the coming days (HAS-372, house times): `fetchedAt` (the older fetch of both planes), `stale` (always written: no fetch, or older than `stale-after`), `houseLoadKwh` / `houseLoadDays` (the mean house load of the last closed days), `performanceRatio` - `solax`, `sofar`: `ratio`, `calibratedOnDays` (0: the initial ratio); `days` - seven from today: `day`, `solaxKwh`, `sofarKwh`, `totalKwh`, `coverage` (of the house load), `category` (`none`, `poor`, `fair`, `good`), `cloudCover` (% while the sun is up), `sunshineHours` (above 120 W/m2 on the ground); `past` - the last two calibrated days: `day`, `solax` / `sofar` - `forecastKwh` (at the ratio in use), `actualKwh`; `hourly` - the next 48 hours from the hour now: `hour`, `solaxKw`, `sofarKw`, `cloudCover`; `outlook` - `sunBackOn` (the first fair or good day), `daysWithoutSun`. A value not known is left out |

# Database

`home-automation-energy`, owned by `doadmin` like every database of the cluster: the user of the
services needs `GRANT USAGE, CREATE ON SCHEMA public` before the first start, or Flyway fails with
`permission denied for schema public`.

- `V1` is an empty baseline - the tables come with the tasks that store something. Its first run
  creates the history table of Flyway, which proves the grant.
- `V2` (HAS-327) `grid_reading`: the grid meter once a minute, a row only when a value changed - the power
  per phase and in total (W, signed), the energies taken and returned (kWh), the voltage per phase. Kept
  730 days (the retention of HAS-331).
- `V3` (HAS-328) `inverter_reading` (an inverter by its registry id: the PV power together and per string, the AC power, the run mode in words, the temperature, the daily yield) and `battery_reading` (SOC,
  power, voltage, current, temperature): once a minute, a row only when a value changed.
- `V4` (HAS-334) `grid_outage`: one row an outage of the grid - its start and end (`ended_at` NULL while it
  lasts, at most one such row: a partial unique index), the state of charge at the start, at the end and the lowest,
  the last notification and the alert of a low battery (so that a restart neither repeats nor forgets them).
- `V5` (HAS-332) `source_alert`: one row an episode of a source - `source` (`solax`, `meter`, `phase a` / `b` / `c`),
  `kind` (`silent` for the first two, `overload` for the phases - checked), since when, the last notification (NULL while
  the alert has not got through) and the end (`closed_at` NULL while it lasts, at most one such row a source: a partial
  unique index).
- `V6` (HAS-329) `source_alert.detail`: the alarms of the SOLAX in the same table - kind `alarm`, source `solax`, `detail`
  `<error code>|<start time>|<name>` (required for an alarm, null for the other kinds - checked); at most one open row a
  source, kind and detail.
- `V7` (HAS-330) the faults of the SOFAR in the same table - source `sofar`, kind `alarm`, `detail` the words of the
  fault; both checks take the new source (the SOFAR is never `silent`).
- `V8` (HAS-331) `battery_reading.charged_today` / `discharged_today` (the daily counters of the SOLAX battery) and
  `energy_day`: one row a closed day, keyed by the date - the totals of the day in kWh, the self-consumption and the grid
  share, the cross-check of the SolaX cloud and the time it was closed; kept forever. The readings of V2 and V3 are kept
  730 days (`energy.history.retention`).
- `V9` (HAS-333) the inverter that does not produce in the sun in `source_alert` - kind `production`, source `solax` or
  `sofar`, no detail; at most one open row an inverter.
- `V10` (HAS-337) `planned_outage`: one row an outage Tauron announced for the house - its id at Tauron and its start
  (the days of one work share the id), the end, `kind` (`planned`, `unplanned`), `scope` (`street`, `town`), the words,
  when it was first and last seen, the notice still to be told (`new`, `changed`, `moved`, `cancelled`), the start before
  a move, the last notice and the two reminders, `closed_at` / `closed_as` (`ended`, `cancelled`, `moved`) once no longer
  announced and `skip_automation`; at most one open row an id and a start (a partial unique index).
- `V11` (HAS-336) `battery_charge_run`: one row a charge of the battery - when and by whom (`dashboard`, `automation`)
  it was asked, the target SOC and the window, the command and its last status, when the inverter took it, the SOC at the
  start and at the end, the end (`target`, `window`, `cancel`, `failed`) and its failure, the command that set the
  baseline back; at most one run without its end (a partial unique index).
- `V12` (HAS-338) `energy_automation` - one row, the settings of the automatic charge (the switch off, 100 %, 5 kW, 60 min
  by default; checked); `planned_outage.charge_run_id` and `battery_charge_run.planned_outage_id` - an automatic run and its
  outage.
- `V18` (HAS-506) `grid_reading.a_current` / `b_current` / `c_current` (A) and `frequency` (Hz - one value, the phase furthest
  from 50 Hz, as the frequency alert judges it); NULL in the rows written before, kept 730 days as the rest of the row.
- `V22` (HAS-523) `load_shedding`: one row an episode of the load shedding - `started_at`, `ended_at` and `ended_by`
  (`grid`, `switch`) together, at most one open (a partial unique index); `energy_automation.load_shedding` - its switch,
  on by default.
- `V23` (HAS-524) `shedding_plug`: one row a plug of the load shedding by its name - its state (`none`, `off before`,
  `waiting`, `cutting`, `cut`, `by hand`) and since when, written as an upsert; `shedding_plug_command` - every command
  (`off`, `on`) with its outcome (`taken`, or `failed` with its cause), kept.
- `V24` (HAS-525) `load_shedding_message`: one row a message told to the household - the episode (`episode_started_at`),
  the event (`started`, `running`, `over`), the plugs named and when it was told; kept.
- `V25` (HAS-563) `electrolux_token`: one row - the refresh and the access token of the Electrolux cloud, when the access
  token lapses and when the pair was taken; empty until the first refresh, replaced by every refresh (the refresh token
  rotates).
- `V26` (HAS-567) `load_shedding_message` takes the event `cut` - a load cut after its work.
