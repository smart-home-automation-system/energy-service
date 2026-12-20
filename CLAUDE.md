# energy-service

The energy of the house (epic HAS-324): the grid meter, the SOLAX and SOFAR inverters, the SOLAX
battery and the SolaX cloud - readings, history, the balance of the grid, alarms, and charging the
battery before a planned outage. Scaffolded by HAS-325; the features come with HAS-326 onwards.

Part of the smart-home-automation-system organization — org-wide conventions, the
repository map and working rules come from the workspace-level context
(`organization-repository/claude/organization.md`). The user writes the code in this
repository themselves; Claude's default role here is analysis, code review and security
review - the owner had Claude implement the scaffold (HAS-325), the grid meter (HAS-327), the
SOLAX (HAS-328), the outages of the grid (HAS-334, told only once confirmed - HAS-569), the monitor of the sources (HAS-332), the SolaX cloud (HAS-329),
the SOFAR (HAS-330), the balance, history and days (HAS-331), the production watch (HAS-333), the planned outages of
Tauron (HAS-337), the charge of the battery (HAS-336) and its automation before an outage (HAS-338), the daily energy
summary (HAS-339), the irradiance forecast (HAS-371) and its judgement and calibration (HAS-372), the readings of the
eLicznik portal (HAS-340), the battery reserve (HAS-494), the grid frequency alert (HAS-503), the history of the voltage, the current and the
frequency (HAS-506), the outages seen after the fact (HAS-505), the settings of the SOLAX read from its dongle
(HAS-518), the battery below its reserve (HAS-495), the state of the load shedding (HAS-523), its plugs (HAS-524), its messages to the
household (HAS-525), the oven read from the Electrolux cloud (HAS-563) and told to the household (HAS-564), the loads cut after their work
told to the household (HAS-567), the grid balanced hour by hour as Tauron settles it (HAS-612), and reviews
them in IntelliJ.

## Role in the system

- Is called by: the dashboard through `api-gateway-service` (`/home/energy`, `/home/energy/**`,
  every method - the "Energia" panel of HAS-341).
- Consumes: `device.prod.energy` on `/device` (user `device`) - every device event, of which only the grid
  meter is read (HAS-327).
- Calls: the Shelly Pro 3EM over its RPC (`EM.GetStatus`, `EMData.GetStatus`, HAS-327); the dongle of the
  SOLAX over its local API and `database-service` for the inverters of the device registry
  (`GET /home/device/registry?kind=inverter&enabled=true`, HAS-328). The SolaX Developer Platform (HAS-329,
  `openapi-eu.solaxcloud.com`). The Solarman Open API for the SOFAR (HAS-330, `globalapi.solarmanpv.com`). weather-service for the illuminance of the
  station (HAS-333, `GET /home/weather/current` by k8s DNS). The public API of Tauron Dystrybucja (HAS-337,
  `www.tauron-dystrybucja.pl`, no login). The forecast API of Open-Meteo (HAS-371, `api.open-meteo.com`, no key). The
  eLicznik portal of Tauron Dystrybucja (HAS-340, `logowanie.tauron-dystrybucja.pl` and `elicznik.tauron-dystrybucja.pl`,
  the login of the owner - no official API). The Electrolux Group Developer API for the oven during the load shedding
  (HAS-563, `api.developer.electrolux.one`, an API key and the rotating tokens of the owner's account) - read only.
- Writes: the Self Use work mode of the SOLAX through the SolaX cloud - a charge from the grid, the standing Self Use
  after it (the baseline or the battery reserve, HAS-494) and the reserve itself
  (HAS-336), at most one command a minute. The plugs of the load shedding (HAS-524): their output 0 over HTTP - a Gen1 by
  `/relay/0`, a Gen2+ by `Switch.Set` - cut during an outage and switched back on after it.
- Publishes: the alerts, reminders and infos of the outages of the grid to the exchange `notification` of
  `/notification` (user `notification`, `notification-rabbitmq-password`; HAS-334) - the loss, a low battery and
  the return marked for an SMS; the silence of the SOLAX dongle and the grid meter and the overload of a phase
  (HAS-332), Discord only; the alarms of the SOLAX from the SolaX cloud (HAS-329); the faults of the SOFAR (HAS-330); an inverter that does not produce in the sun (HAS-333); the planned outages of Tauron (HAS-337) - those of the
  street of the house and their reminders by SMS; the daily energy summary (HAS-339), an info at 21:30; the grid
  frequency off its band (HAS-503), Discord only; a battery reserve the inverter does not hold (HAS-518) and the battery below its
  reserve (HAS-495), Discord only. In the `household` category (HAS-525, JSON `HouseholdNotification`, worded by
  notification-service >= 0.16.0): the load shedding started, the loads still at work (the oven among them since HAS-564), the loads cut after their work (HAS-567,
  notification-service >= 0.19.0 words it on Discord only) and the load shedding over.
- Uses libraries: `cholewa-commons` 2.0.0 since HAS-494 (Boot 4.2.0, `spring-boot-starter-rabbitmq`; 1.14.0 since HAS-340) (the pooled `ConnectionFactory`, the required
  properties, the scheduler pool and `ScheduledPass`, the error contract, `NotificationConnection` and the
  `...Sms` methods of `NotificationPublisher` - HAS-334), `smart-home-sdk` 1.31.0 since HAS-612 (a no-op bump - the events of the sauna are not published here; 1.30.0 since HAS-567: `load shedding device cut` published here; 1.29.0 since HAS-581 - a no-op bump - the new household events of heating and gate are not published here, both switches over `HouseholdEvent` have a default; 1.27.0 since HAS-523 - the household events of the load shedding are published from HAS-525; the registry is read by
  `?kind=inverter`; the kind `inverter` and `InverterBinding`, HAS-326),
  `shelly-client` 2.8.0 since HAS-568 (`uptime` of the Gen1 `/status`; 2.7.0 a no-op bump) and since HAS-340 **with its beans on** (`ShellyRpcClient`, `ShellyGen1Client`,
  `ShellyMqttDecoder`; pinned by `EnergyServiceApplicationTest`) - 2.3.0 brought `EmStatus`, `EmDataStatus`
  and their RPC reads for HAS-327.
- Database: own database `home-automation-energy`, pool 2 - with it 20 of the 47 connections of the
  managed database are allotted to this project (23 with ristretto).

## Build & run

- Build + tests: `mvn verify` - **needs a Docker** since HAS-331 (`HistoryRepositoryTest`, Testcontainers PostgreSQL 17:
  the SQL of the history, the days and the retention; it fails without a Docker, it is not skipped).
- Local run: `home,local` Spring profiles, port `6014` (Actuator `8014`); in-cluster port `6200`,
  Actuator `8200`. Needs `database-password` and the other `database-*` values. **The real values
  are the production database** - a migration is rehearsed on a throwaway PostgreSQL, never by a
  local run (the recipe of water-service: PostgreSQL with `-c ssl=on` and the snakeoil
  certificate, `MSYS_NO_PATHCONV=1` in Git Bash; V1 was run that way, as a user granted
  `USAGE, CREATE` on `public` only).
- Spring Boot 4.2.0 since HAS-494 (`spring-boot-starter-rabbitmq` in place of `spring-boot-starter-amqp`; the host and port of the second connection from `RabbitConnectionDetails`), the plugins of Maven by the Boot parent except tidy, logbook
  4.2.0; own libraries on the latest releases, as the org rule asks of
  every service task.
- **Imports, never a fully qualified class name in code** (owner, 2026-11-12; HAS-435 removed the last ones): a class
  of another package is imported, also in tests - no `org.springframework.http.MediaType.APPLICATION_JSON`,
  `org.mockito.Mockito.times(1)` or `new java.util.ArrayList<>()` inline. Before a change is done, search the diff for a
  package path followed by a class name outside the `import` and `package` lines.

## Specifics

- **One instance, never scaled**: the readings and the alarms live in memory, so the
  Deployment is `Recreate`.
- **`database-password` has no default**, unlike the reference: `cholewa.required-properties`
  refuses the start before the first bean, so neither Flyway nor the pool tries a placeholder as
  the password. The `test` document gives it a value; the other `database-*` values keep their
  placeholders (a wrong host fails at the first query and at Flyway).
- **`V1` is an empty baseline** (only a comment): Flyway applies it and writes its history table,
  so the start has no `No migrations found` WARN and proves the grant.
- **`GET /status` is an object since HAS-334** (`sources` and `grid`; a bare list of the sources before - Bruno
  was its only reader). **It answers a source not known with `reachable: null`** - every source after a start
  until its first reading or read - written out as `null`, never left out or
  `false`; `lastReadingAt` is left out while there is none. `EnergySource` holds the order and the
  wire names (`solaxCloud`), the contract of the dashboard.
- **`GET /alerts` is the open alarms of the dashboard** (HAS-341): every row of `source_alert` with no `closed_at`,
  newest first, one derived query; the `detail` of a SOLAX alarm (`<code>|<start>|<name>`, V6) is answered as its
  name, the fault of the SOFAR as stored, the other kinds without one. A new kind of episode in `source_alert` reaches
  the dashboard by itself - it prints a kind it does not know as it comes; give it a text there.
- **Scheduling is off under `test`** (`SchedulingConfig`, `@Profile("!test")`); every reactive
  `@Scheduled` method is wrapped in `ScheduledPass.bounded`, its limit below its delay and pinned by a
  test that hangs the pass (the reconciliation 1 min, the snapshot 50 s); the scheduler has the pool of
  10 of the library.
  The outage watch: every 15 s, bounded at 14 s. The load shedding watch: every 15 s, bounded at 14 s; its plugs every 30 s, bounded at 28 s; its messages every 15 s, bounded at 14 s; the oven every 60 s, bounded at 50 s, and the keeper of its tokens every hour, bounded at 50 s. The monitor of
  the sources: every minute, bounded at 50 s.
- **The broker**: one connection, the auto-configured one, to `/device` (user `device`, `rabbitmq-password`),
  the listener with manual ack, prefetch 3 and observation (`EnergyServiceApplicationTest`). The notifications
  go over a second connection that is **not a bean** (`NotificationConnection` of `cholewa-commons`, built by
  `NotificationRabbitConfig` - since HAS-334): a `ConnectionFactory` bean would switch off the auto-configured one
  with its listener settings. `NotificationRabbitConfig` / `NotificationConnectionProperties` are one of the nine copies
  (heating, blinds, weather, light, amx, water, gate, safety and this one) - kept as copies by the owner's choice; a change goes into every copy. Since HAS-494
  (Boot 4.2.0) this copy takes the host and port from `RabbitConnectionDetails`; the others follow with their move to 4.2.0.
- **The grid meter** (HAS-327, package `meter`):
  - Known by `energy.meter.device-id` and `energy.meter.address` from the manifest, **not by the registry**:
    the Pro 3EM is there already as the BTHome gateway 79 of the garage gate sensors, and one device is one
    entry. Both have no default (`cholewa.required-properties`).
  - `DeviceEventConsumer` hands every event to `MeterEventRouter`, which picks the meter **by the routing key
    before a body is read** - another device, or a component of the meter that is not `em:0`, `emdata:0` or
    `online`, leaves no log line (about 130 messages a minute). A body that is not its topic is a WARN without
    the body; nothing errors out of the listener (`.contextCapture()` last).
  - `GridMeterTracker` holds the state in one `AtomicReference`: the readings and the counters with the house
    time they arrived at (cut to microseconds), `online` from the last will / a reading. **The later arrival
    wins**, MQTT or RPC - that is the reconciliation after a gap of the broker.
  - `MeterReconciliation` reads both over RPC 5 s after the start and every 5 min (bounded at 1 min, each call
    its own `onErrorResume`); a failed read changes nothing - MQTT owns `online`.
  - `GridSnapshot` writes `grid_reading` (V2) every minute, **only when a value changed** (the last row in
    memory; after a start the first one is written). The counters are Wh on the meter, kWh in the table and
    the API - a decimal shift (`BigDecimal.movePointLeft`), not a division (891057.42 / 1000 has a binary
    tail). **The currents and the frequency since V18** (HAS-506): **one frequency, the phase furthest from 50 Hz**
    (`GridFrequency`, which the frequency alert reads too, decided 2026-11-24: the phases of one
    grid share their frequency, and the one off the band is what the chart is looked at for), stored as the meter sends it
    - **no rounding, no dead band**: the powers move every minute, so a row is written every minute anyway and a
    frequency moving by 0.01 Hz adds none. Their history (`grid-voltage-a|b|c`, `grid-current-a|b|c`, `grid-frequency` of
    `/history`, pinned by `MetricTest`) starts with the deploy of 0.20.0; the rows before answer no point.
  - `GET /grid` (`GridService`) is the state in memory, never a call to the meter: what was not sent is left
    out, `stale` always written - no readings, older than `energy.meter.stale-after` (PT2M, 30 s - 1 h) or the
    meter off the broker; `direction` by `GridDirection.DEAD_BAND_WATTS` (20 W).
  - **Verified outside the cluster** (2026-10-27): the jar with `home,local` against a throwaway PostgreSQL
    (V2 after the released 0.1.0) and the real meter over RPC - `/grid` matched `EM.GetStatus` within one
    reading, the first snapshot written a minute after the start.
- **The inverters come from the device registry** (HAS-328, package `registry`): `InverterRegistry` reads
  `?kind=inverter&enabled=true` at the start and every 5 min (bounded at 1 min); a failed read keeps what it had,
  and before the first read succeeds nothing is known - `GET /inverters` answers `503 REGISTRY_UNAVAILABLE`. One
  inverter per brand (`of(InverterBrand)`). The client of database-service has the timeouts and pool limits of
  appliance-service (`DatabaseServiceClientConfig`, `internal.service.database`).
- **The SOLAX** (HAS-328, package `solax`):
  - `SolaxClient` posts `optType=ReadRealTimeData&pwd=<registrationNumber>` form-encoded to `http://<address>/`, a
    **new connection for every read** (`HttpClient.newConnection()` - the dongle is small), 3 s to connect, 5 s to
    answer, nothing retried. The dongle answers **`text/html`**, so the body is parsed by `Type33`, not by the
    codecs. A wrong registration number answers 200 with `0:code,message:"failed"}` (not JSON -
    `RegistrationRefusedException`); a request without `pwd` gets no answer; an empty `pwd` is accepted (firmware
    1.007.02) - the registry number is sent anyway. The registration number travels in the body Logbook logs,
    within the accepted LAN-only access (HAS-326).
  - `SolaxReader` reads every `energy.solax.interval` (PT15S, 10 - 60 s; bounded at 9 s): nothing while the registry
    has no SOLAX with an address and a registration number; an answer for another inverter serial than the
    registry's, or one without that serial, is a failed read; so is a word of `Data` that is not a number. A failed
    read - and a SOLAX gone from a registry that was read - marks the SOLAX unreachable and keeps its last reading.
    Its WARN is **one an hour per kind of failure** (`FailureLog`: the class and the cause before its details;
    another kind at once, an INFO on the return) - a dongle that is off is not a WARN every 15 s. The `@Scheduled`
    of the reader has `timeUnit = SECONDS`, so a bare number of `energy.solax.interval` is seconds there too.
  - Known and accepted: the staleness compares house times (`LocalDateTime`), so in the hour the clocks go back a
    reading from before the change looks up to an hour newer - as in `GridService`.
  - `SolaxTracker` holds the state in one `AtomicReference`; a change of the run mode is an INFO with its raw code.
  - `SolaxSnapshot` writes `inverter_reading` and `battery_reading` (V3) every minute, each only when a value
    changed - the PV of both strings together and each string, 0 at night.
  - The API: `GET /inverters` (every inverter of the registry; one without a reading with its registry entry and `stale` -
    the SOFAR since HAS-330 below), `GET /inverters/{solax|sofar}` (`404 NOT_FOUND_INVERTER`), `GET /battery` (`remainingKwh` = SOC of
    `energy.solax.battery-capacity`, 26.5 kWh, the usable capacity SolaxCloud gives; `direction` by
    `BatteryDirection.DEAD_BAND_WATTS`, 20 W), `stale` after `energy.solax.stale-after` (PT1M) or a failed read;
    `GET /status` - `solax.reachable` is the last read. A value the map does not establish is left out.
- **The outages of the grid** (HAS-334, package `outage`) - what is easy to break:
  - **Only the SOLAX knows the grid** (owner, 2026-10-23): the Pro 3EM goes dark with an empty battery or the
    inverter off, the cluster runs in the house; the cloud read has no `deviceStatus`. `GridSignal` per reading:
    **LOST** - run mode 6 / 7, or all three voltages at the grid connection point (Data[167-169]) below 100 V;
    **PRESENT** - not in EPS and all three at 100 V or more, **in any run mode** (the task said "run mode 2": the
    SOLAX answered **run mode 21**, outside its list, with the battery empty while the house took from the grid -
    sample 2026-10-29, so the return would never be seen then); **NOT_KNOWN** - one or two phases down or a voltage
    missing, the state holds.
  - `OutageRules` decides without I/O (`OutageRulesTest`): a reading counts once (its house time), **two in a
    row decide**, the outage starts / ends at the first of them; the lowest SOC kept; below
    `energy.outage.low-soc` (20) one alert more, once an outage; a reminder every `energy.outage.reminder-every`
    (PT1H) from the last notification. The words are `OutageMessages` - English, one GSM SMS with "ERROR: " in
    front (pinned); the time left is the energy above the 10 % EPS floor at the power the battery gives now, left
    out while it does not discharge.
  - `GridOutageWatch` (every 15 s, bounded at 14 s) runs them: **nothing is decided before the open outage is read
    from the database** (a failed read tried again next pass) - a restart during an outage keeps its row and the
    SOLAX closes it; a restart while the database cannot be read decides nothing until it can. Then **memory first**
    (the /code-review of HAS-334: the database is managed, outside the house, and must not hold an alert back): the
    decision is held at once, the notifications sent, then the row stored - one the database does not take stays in
    `GridWatch.unsaved` and is tried with every pass, the newest row of an outage replacing an older one (it holds
    everything), the open outage taking its id once stored. Each notification is cut off after 5 s (6 s until HAS-569:
    two now fit in 10 s, leaving 4 s of the bound to the store while the broker hangs) and swallowed with its text at ERROR.
    **Told only once the broker confirmed it** (HAS-569 - on 2026-11-30 the reminder of 14:44 was lost: RabbitMQ was
    not up yet after the power loss, `lastRemindedAt` had been moved before the publish and the next reminder came an
    hour later): the decision opens and closes an outage at once, but what a notice marks is marked by
    `OutageRules.told` only after `NotificationPublisher` completed (correlated confirm, no return) - the loss
    (`loss_told`, `last_reminded_at` moved to then: the reminders count from the alert that got through), the low
    battery (`low_soc_alerted_at`), the reminder (`last_reminded_at`), the return (`end_told`). A notice not
    confirmed is decided again with the next pass, worded with the reading then - at most two attempts a pass (the
    return, the loss, or the low battery and the reminder: those two wait for the loss to be told), so the broker down
    costs one attempt a pass and its return one message, never a backlog. A notice that timed out but was delivered
    late is sent again - rather twice than never. A low battery at the time the loss is told gets no second SMS
    (`LOSS_LOW_SOC`: the alert of the loss tells the SOC). The marked row becomes `unsaved` and is stored after the
    notices of the pass; an outage closed is held as `GridWatch.untoldEnd` until its return is told (dropped by a new
    loss - its alert tells more), and takes the id of the closed row once stored, so the told row is an update. `/status` answers the
    grid `null` while the SOLAX is stale (an open outage stays `lost`). An answer of the dongle shorter than 170
    words reads as before, without the grid point (`gridPoint` null - not known). Loss, low battery, return:
    `publishAlertSms` / `publishInfoSms`; the reminder `publishReminder` (no SMS).
  - `grid_outage` (V4) holds at most one open row (partial unique index `grid_outage_one_open`, checked on the
    rehearsal); `last_reminded_at` and `low_soc_alerted_at` are there so that a restart neither repeats nor forgets.
    `loss_told` / `end_told` (V27, HAS-569, `TRUE` by default - the rows before and the rows of an older version count
    as told): a live row opens with neither and closes with `end_told` false. After a start the open row tells its loss
    again while `loss_told` is false; with none open the latest live row (`findFirstByInferredIsFalseOrderByStartedAtDesc`)
    closed with `end_told` false is held as `untoldEnd` and its return told. A rollback below 0.32.0 is safe: the older
    version ignores both columns (it takes an untold loss for told by its `last_reminded_at`).
  - **The limit**: with the battery empty or the inverter off the service is down with the house - an outage is
    told live only while the inverter runs. **An outage that began and ended while the cluster was down is seen after
    the fact since HAS-505** (below).
    After a start the grid is `null` until two reads agree, never read as present.
  - **Rehearsed** (2026-10-31): the released 0.3.0 image applied V1-V3 on a throwaway PostgreSQL with SSL (a user
    with `USAGE, CREATE` on `public` only), the new jar V4; a second open row refused by the index; a restart with
    an open row logged "still open", answered `grid: lost` and the row in `/outages`, the due reminder failing on
    the missing broker without stopping the pass.
- **The outages seen after the fact** (HAS-505, package `outage`) - what is easy to break:
  - **Why**: on 2026-11-24 between 07:00 and 08:00 Tauron switched the town to a generator; the battery was at its 10 %
    floor, so the SOLAX could not go into EPS and the inverter, its dongle, the Pro 3EM and two nodes of the cluster went
    down with the house - the live watch never saw the outage.
  - **The fields of `sys` of the real Pro 3EM** (firmware 2.2.1, `Shelly.GetStatus` read 2026-11-24 20:51): `uptime` (s,
    a whole number - 49940 then, a start at about 06:58), `unixtime`, `time`, `reset_reason` (**1** then - the power-on of
    the ESP32; 3 is a restart of the software, 4 - 7 a crash or a watchdog, 9 a brownout), `utc_offset`, `ram_*`, `fs_*`,
    `cfg_rev`. The MQTT decoder of shelly-client reads no `sys` and none was added: `MeterSys` reads it from the raw map of
    `ShellyRpcClient.status`; an answer without a numeric `uptime` of 0 or more is a failed read.
  - `MeterRestartWatch` - every minute, bounded at 45 s: the status of the meter, its start (now - uptime) against
    `meter_uptime` (V19, one row the migration inserts - read once after a start, then held). `MeterRestartRules` (pure):
    a start after `seen_at` with reset reason 1 is an outage between `seen_at` (the meter last seen, at the latest the
    start of the outage) and the start (at the earliest its end); another reset reason a restart of the meter (INFO), none
    not conclusive (WARN) - **nothing stored for either**. Brownout (9) is not taken for a loss.
  - **Never over an outage stored live**: the open outage and the unsaved row of `GridOutageWatch` (in memory) and
    `existsOverlapping` of the table (an open row, touching ends included) - an outage the SOLAX saw in EPS ends when the
    meter starts, so both lie on the window.
  - **The row of the meter is written only after the outage was stored**: a store that fails leaves `meter_uptime` as it
    was, so the next pass decides it again (and finds it stored through the overlap if the write had happened). A status
    that does not answer decides and writes nothing - its first failure in a row a WARN, the answer after it an INFO.
    The one gap: a pass cut off by its bound after the row was stored and before the info was published tells nothing
    (the row is the truth, the info is Discord only).
  - **The start is worked out on the timeline** (`clock.instant()` less the uptime), then in house time; `seen_at` is a
    house time, so in the hour the clocks go back an outage that began in the repeated hour may be missed - known and
    accepted, as the staleness of the readings.
  - `grid_outage.inferred` (V19, default false): the live watch makes its rows with the constructor of eight arguments,
    never inferred; an inferred row is closed at birth, so the partial unique index and `findFirstByEndedAtIsNull` never
    see it. `GET /outages` answers `inferred` always. One info on the technical channel (`publishInfo`, cut off after 6 s,
    swallowed), no SMS - the house was down, the household knows.
  - **Rehearsed** (2026-11-24): the released 0.20.0 image applied V1-V18 on a throwaway PostgreSQL with SSL with a live
    outage stored, the new jar V19 against a stub of the meter answering `uptime` 60 and `reset_reason` 1 after `seen_at`
    was set 5 min back: the inferred row stored between the two, the live row `inferred: false`, `/outages` answering the
    flag, the info failing on the missing broker without stopping the pass.
  - Proven by a real event only (owner rule: no grid cut on purpose).
- **The monitor of the sources** (HAS-332, package `monitor`) - what is easy to break:
  - **Silence is judged by whole passes and kind of call, never by time alone** (HAS-109): the SOLAX is out only while
    its reader fails (`reachable: false`) and nothing came for `solax-silent-after`; the meter only while its last
    `EM.GetStatus` failed (`GridMeterState.rpcReachable`, set by `MeterReconciliation` - **the readings call, not the
    counters**) and nothing came on MQTT nor RPC for `meter-silent-after`. The broker down alone is no silence: the
    reconciliation reads the meter every 5 min - which also means a silent meter is seen 5 to 10 min late.
  - A source never heard since the start counts from the start (`startedAt` of the monitor); one only not known
    (`reachable` / `rpcReachable` null) is neither out nor back. **Back** is a reading after the episode opened - an
    episode opens at the time the source was last heard (HAS-296: never "back" on a restart only).
  - `SourceRules` decides without I/O (`SourceRulesTest`): one alert a pass naming every silent source, a reminder every
    `reminder-every` from the last notice, returns first; the overload per phase - above in **every** pass for
    `overload-after` (a pass below or a stale reading counts anew), one warning an episode (`publishReminder`, level
    `warn`), below for as long an info; the episode ends at the first pass below. **The opening is held at once, what a
    notice changes (told, closed) only once it was published** - so an alert that failed is tried again with every pass,
    and the return of one that never got through says so (`last_told_at` NULL).
  - `SourceMonitor` runs it **memory first** as `GridOutageWatch`: nothing before the open episodes were read
    (`findByClosedAtIsNull`, tried again with every pass), then the decision held, the notices sent (each cut off after
    6 s; six of them fit the bound), then every unsaved row stored - one the database does not take stays in
    `SourceWatch.unsaved`, one an episode (the newest), and the open one takes its id once stored.
  - `source_alert` (V5): `source` and `kind` checked together (silent: solax, meter; overload: phase a / b / c), at most one
    open row a source (partial unique index `source_alert_one_open`). **A new source is a migration
    of both checks** (the SOFAR, V7 - its faults as `alarm` rows, not a constant of `Source`: it is never `silent`); an open row of a source this version does not know is logged and left.
  - **Rehearsed** (2026-11-01): the released 0.4.0 image applied V1-V4 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), the new jar V5; with no meter and no broker (`meter-silent-after` 1 min) the
    meter episode was stored with `last_told_at` NULL and the alert tried every minute; a second open row and
    `phase a` / `silent` refused; a restart logged "still open" and kept the row.
- **The SolaX cloud** (HAS-329, package `solaxcloud`) - what is easy to break:
  - **Every answer is HTTP 200 with a `code`**: 10000 success, 10400 bad credentials, 10402 an invalid token (the
    message quotes the token back), 10500 "no permission" (a battery asked by its own serial). The token answer is
    `{code, result: {access_token, expires_in}}` - judged by the token being there, not by the code. A failure is a
    `SolaxCloudException` with the code alone - **never the body or the message of the cloud**.
  - **Logbook**: `LogbookConfig.maskingBodyFilter` replaces the body filter of Logbook (its bean steps back), so it
    merges `BodyFilters.defaultValue()` (access_token, client_secret) with the mask of the quoted token and, since
    HAS-330, the JSON fields of Solarman (`appSecret`, `email`, `password`, `access_token`, `refresh_token`, `uid` - a
    number, so `replacePrimitiveJsonProperty`, not the string-only filter); `solarmanQueryFilter` merges the default query
    filter with the `appId` of the token request. The Authorization header is masked by the default header filter. A new
    bean of `BodyFilter` or `QueryFilter` must keep the default. Checked on the rehearsal of HAS-330: no secret, account,
    hash or appId in the log of a real token request.
  - **The token** is held in an `AtomicReference`, taken anew a day before it expires and once after 10402 / HTTP 401
    (a second refusal is a failure, not a loop); "bearer" with a lowercase b.
  - **The battery is asked by the serial of the inverter** with `deviceType=2&requestSnType=1`; the answer's `deviceSn`
    is the battery's, checked against `batterySerialNumber` of the registry before it is served.
  - `SolaxCloudReader` (every interval, bounded at 50 s): the inverter, then its battery; a failure keeps the last
    answers, one WARN an hour (`FailureLog`, public since). The services answer the cloud only while the dongle is stale
    and the cloud answer fresh (`stale-after` by `plantLocalTime`); `gridPower` of the cloud has no established sign
    and `deviceStatus` came back null - neither is read. The plant's `dailyYield` is the inverter's `dailyACOutput`, not
    its `dailyYield` (2.5 against 4.0 kWh on 2026-11-01) - for HAS-331.
  - `SolaxAlarmWatch` (every alarm interval, bounded at 1 min): the first page of the ongoing alarms (more is a WARN)
    against the open `alarm` rows; **the table follows the broker** (light-service): a row only once its notice was
    published. `SourceMonitor` reads only `silent` and `overload` rows (`KINDS`). The codes of `ignored-alarm-codes`
    (17 "Bat Power Low", owner 2026-11-01: the battery at its floor, almost daily) are left out before the decision.
  - **The writes are prepared, not sent**: `setSelfUse(JsonNode)` and `requestStatus` - the body is the caller's; the
    documentation of the platform is behind its login, so the charge task verifies the fields with the owner first.
  - **Rehearsed** (2026-11-01): the released 0.5.0 image applied V1-V5 with an open meter row, the new jar V6; two alarms
    open at once, the same one twice refused, an alarm without detail refused; the monitor took up only the meter row.
- **The SOFAR** (HAS-330, package `sofar`) - what is easy to break:
  - **The owner's decision (2026-11-02)**: the Solarman Open API, granted by Solarman; the RS-485 gateway of the task's
    variant B is not needed. The logger runs its MQTT firmware (tcp/8899 closed) - there is no local path.
  - `SolarmanClient`: the token by `POST /account/v1.0/token?appId=&language=en` with `{appSecret, email, password}` - the
    password as its **lowercase SHA-256** (`energy.sofar.cloud.password-sha256`, validated as 64 hex digits); a personal
    token of the account reads the plant (no organisation token). `expires_in` is **a string of seconds** ("5183999", 60
    days). Every answer is HTTP 200 with `success`; `2101019` an invalid token (taken anew once, as the SolaX cloud),
    `2101025` refused credentials, `2101016` a device without records - a `SolarmanException` with the code alone.
  - `SofarReading.of` maps `dataList` by `key` (pinned by `SofarReadingTest` on `src/test/resources/solarman/`, the answer
    of 2026-11-02 10:19 with an invented serial): `PVTP` the panels, `DP1`/`DV1`/`DC1` and `DP2`/... the strings,
    `T_AC_OP` the AC side, `AP1-3`/`AV1-3`/`AC1-3` the phases, `A_Fo1`, `INV_ST1` the state **in words** ("Grid connected"),
    `Sta_1`-`Sta_9` the faults **in words**, empty when none - not bits, so the alert names the words; `T_MDU1` the power
    module °C, `Etdy_ge1` / `Et_ge0` kWh. `collectionTime` (epoch s) is `measuredAt`. The inverter's own grid counters
    (`PG_Pt1`, `t_gc1`, `Et_pu1`) are its output side, not the house - not read. An answer of another `deviceSn` is a failed
    read.
  - `SofarReader` every `energy.sofar.cloud.interval` (PT5M, 1 - 60 min, bounded at 50 s): **reachable only for a fresh
    reading** - collected within `stale-after` (PT15M) - since the cloud keeps answering the last reading of a logger that is
    off; a failed read, a read cut off by the bound (only before its reading - `flatMap` cancels its source after it too,
    hence the flag) and a SOFAR gone from a registry that was read mark it unreachable, the last reading kept.
  - **The faults are decided inside the read** (`SofarFaultWatch.check`, not scheduled - the /code-review of HAS-330: a
    watch of its own could miss a fault of one reading): only a fresh reading decides; rows `sofar` / `alarm` with the words
    as `detail` (cut to 200), the table follows the broker as `SolaxAlarmWatch`. `SolaxAlarmWatch` reads its rows by source
    and kind since (`findByClosedAtIsNullAndSourceAndKind`), so the two never close each other's rows.
  - `V7` adds `sofar` to both checks of `source_alert` (`alarm` only - the SOFAR is never `silent`). **No rollback below
    0.7.0 while a `sofar` row is open**: the `SolaxAlarmWatch` of 0.6.0 reads every open `alarm` row and would close it as
    a SOLAX alarm ("SOLAX alarm over") - close the sofar rows by hand first.
  - `SofarSnapshot` writes `inverter_reading` (inverter 135) a minute when a value changed, at the time of collection;
    `run_mode` NULL - the state of the SOFAR is not one of the run modes of the SOLAX.
  - The API: `state`, `faults` (an empty list without a fault) and `source: solarman-cloud`; no `runMode`, `gridPower`,
    `powerFactor`. `/status`: `sofar.reachable` as above, `lastReadingAt` the time of collection.
  - **Rehearsed** (2026-11-02): the released 0.6.0 image applied V1-V6 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), the new jar V7 with the real Solarman cloud and the registry through a port-forward:
    `/inverters/sofar` answered the reading of 10:34 (PV 300 W, grid connected, no fault), `/status` `sofar` reachable; a
    `sofar` / `silent` row refused; an open `sofar` fault row left alone by the SOLAX alarm watch and announced as over by
    the fault watch at the next fresh reading (kept open while the broker was missing); the SOFAR row of `inverter_reading`
    written with `run_mode` NULL.
- **The balance, the history and the days** (HAS-331, packages `flows`, `history`, `days`) - what is easy to break:
  - **The sign convention** is pinned by `MetricTest` and `FlowsServiceTest`: the grid positive while the house takes, the
    battery positive while it charges, house load = PV + grid - battery. The stored rows keep the signs of V2 / V3.
  - **The pool has 2 connections**: every query of a request or a pass runs one after the other (`Flux.concat`,
    `zipWhen` - never `Mono.zip` of two queries; the service-review of HAS-331), the history one range at a time
    (`OneAtATime`, a copy of weather-service, each cut off after 10 s).
  - `StoredValue` is every column read (table, column, inverter); the SQL is built from it only. `StoredValues` reads a
    value of an inverter by its registry id: empty for an inverter not registered, `REGISTRY_UNAVAILABLE` before the
    registry was read. `Metric` is the wire names of `/history` (pinned) - a stored value, or a sum with signs.
  - **Rows are stored only after a change**, so a sum (`SumSeries`) carries each part from its last bucket, or from its
    last reading before the range; a point only once every part has a value; no min / max.
  - `HistoryRange` is **the fourth copy** (heating, water, weather) - the owner's choice of 2026-11-02, no move to
    cholewa-commons; its violation is `INVALID_RANGE` here. `UNKNOWN_METRIC` (pinned) lists the names, never echoes.
  - `DayCloser` (every hour, bounded at 5 min): every day over and not closed, from `CLOSE_AFTER` (15 min) past its
    midnight - the last SOFAR reading lands up to six minutes late (the /code-review of HAS-331) - at most 31 days back,
    from the day of the first grid row on a new database. **The daily counters of the inverters and the battery are the
    highest value after `COUNTER_SETTLES` (00:30)**: the inverter resets them by its own clock, so the last value of the
    day may be 0 and the first minutes may carry the day before. The grid: the counters at both midnights - not known on
    the first day. A day is inserted once (`EnergyDayEntity` is `Persistable`, always new), never corrected.
  - `CloudDays` keeps the last SolaX cloud answer of each day (the inverter's `dailyYield` - the plant's is the AC output,
    see above - and the plant's `dailyImported` / `dailyExported`); `SolaxCloudReader` reads the plant too since
    HAS-331, its failure logged apart and never making the cloud unreachable. In memory: a restart loses the cross-check
    of the day.
  - `/flows` holds the grid counters at midnight for the day only from `HOLD_AFTER` (5 min) past midnight (the
    /code-review of HAS-331); an inverter not registered or the registry not known is an input not known, never an error.
  - `Settlement` - net-metering by whole months, FIFO of the credit (12 months), from the first closed day; the
    house's estimate, not the invoice. `period-start` 9 (owner, 2026-11-02: the installation started in September 2020).
  - **The opening balance of the settlement** (HAS-562, `energy.settlement.opening`): without it the storage started
    empty on the first closed day (2026-10-27) and November 2026 read 940 kWh bought of 947 imported, while Tauron held
    571 kWh. The invoices of 2026 (read 2026-11-29): July - August left 869 kWh (the storage empty before), September
    962, October **571 kWh - 188 of August, 290 of September, 93 of October**; Tauron draws the oldest lot first and
    leaves the credit of the month itself whole, which is the FIFO of `Settlement` (`SettlementTest` follows the chain
    869 - 962 - 571 within the rounding: Tauron credits whole kWh). `as-of` is the last month the invoice settled:
    **only the months after it are settled** (`DaysService.settle` - the days of October the service recorded are in
    the invoice, never counted twice), the lots held before the first of them and lapsing by their own month; the
    month `as-of` answers `stored` alone, the months before it no settlement (the dashboard prints a field left out as
    a dash). The eLicznik side starts from the same lots - its November 2026 lacks the first days the portal was not
    read for, so its balance is a little high. Validated at the start (different months, none after `as-of`, none
    lapsed by it). **After a later invoice**: compare its storage with `stored` of that month; to re-base, `as-of` its
    month and the lots what is left of each month then. Money stays out (the overpayment of the account is not read).
  - `EnergyRetention` (03:20, bounded at 15 min): batches of 5000, never the latest row of a table / an inverter; the
    days kept forever. `RetentionPropertiesTest` pins the unit (days) and the bounds (31 - 3650 days).
  - **Rehearsed** (2026-11-02): the released 0.7.0 image applied V1-V7 on a throwaway PostgreSQL with SSL, a month of
    synthetic readings a minute, the new jar V8: 30 days closed (the first one without the grid - no row before it), a
    month of history 0.05 s (grid-power) to 0.15 s (house-load) warm, `/months` 0.01 s. **Through the ingress on 0.8.0 the
    sum took 0.53 - 0.8 s** (eight queries one after the other, each a round trip to the managed database): since 0.8.1 a sum
    is one statement (`HistoryRepository.findSum`, the parts joined by `UNION ALL`, the value before the range a row
    without `at`).
  - **The grid of a day is judged by the 3EM** (the gate of HAS-331, 2026-11-03): on 2026-11-02 `/days` imported 40.37 kWh
    against 40.36 of the counters of the 3EM at both midnights; SolaxCloud answered 38.7 (-4.3 %) - the own meter of the
    SOLAX, which read 5 - 100 W below the Pro 3EM on the mapping of type 33. The yield of the SOLAX matched SolaxCloud.
- **The inverter that does not produce in the sun** (HAS-333, package `production`) - what is easy to break:
  - **The metric of the station is the illuminance** (lx, `illuminance` of `GET /home/weather/current`): the WS90 has no
    solar radiation (W/m2) - checked 2026-11-02, the only other light metric is `uv`. About 25 000 lx at the noon of a sunny
    day of late October, 5 000 - 6 000 on an overcast one (the SOLAX gave 400 - 600 W then): the default threshold of
    20 000 lx is a sunny noon in winter. The thresholds are confirmed with the owner on real days (DoD).
  - `WeatherClient` (`weatherServiceWebClient`, the injected builder, 5 s, the pool limits of the database client): an
    answer without a numeric value is no illuminance; one weather-service holds for stale is not known - **an unknown
    input never holds**: the sun never shines then. Its failure is one WARN an hour (`FailureLog`).
  - `SunCalendar` - the third copy (blinds, light; the commons rule allows three), `commons-suncalc` 3.11, visual rise and
    set: the civil dawn and dusk are outside the day of the sun. `energy.location.*` from the manifest, mandatory
    (`cholewa.required-properties`).
  - `ProductionRules` (pure, `ProductionRulesTest`): low = the sun shines and the PV of a judged inverter is below
    `min-power`; low in every pass for `silence` opens one alert (opened at the first low pass), any pass not low counts
    anew; an open one closes with an info at `min-power` or above, sun or not, and reminds every `reminder-every` only in a
    low pass - never at night.
  - `ProductionWatch` (every minute, bounded at 50 s): the inverters as `/inverters` answers them - the SolaX cloud
    standing for a stale dongle; **not judged**: a stale inverter (its availability alert) and the SOLAX in EPS / EPS check
    (the outage alert); its count starts anew. The counts are in memory; the open rows (`source_alert`, kind `production`,
    V9 - solax / sofar, no detail) are read every pass, and **the table follows the broker**: a row is written only once its
    notice was published.
- **The charge of the battery from the grid** (HAS-336, package `charge`) - what is easy to break:
  - **The write replaces the Self Use of the inverter whole, and the API reads none of it** (the documentation of the
    SolaX Developer Platform, read 2026-11-03: `batch_set_spontaneity_self_use` - `minSoc`, `chargeFromGridEnable`,
    `chargeUpperSoc`, charge and discharge windows 1 as hh:mm, `enableTimePeriod2` and windows 2, `businessType` 1). So the
    service writes, and sets back after every run, **the baseline of the owner** (`energy.charge.baseline`, read by him in
    the remote settings of global.solaxcloud.com on 2026-11-03): Self Use, Min SOC 10 %, Charge From Grid Enable to 10 %,
    force charge 00:00 - 00:00 (off), discharge 00:00 - 23:59, period 2 off. **Change it with the inverter**, or every run
    undoes the change. The TOU of SolaxCloud was stopped then (a template with a 13:00 - 14:00 Charging slot exists).
  - A charge: the floor and the discharge window of the baseline, the grid up to the target, the window from the minute of
    the request to `until` or the estimate (the SOC to the target of 26.5 kWh at 5 kW plus an hour, at most 23 h); across
    midnight period 1 to 23:59 and period 2 from 00:00 (`SelfUseCommand`, pinned whole by `SelfUseCommandTest`). The window
    is a time of a day - left set it would charge again the next day, so **every end sets the baseline back** (owner,
    2026-11-03: target, window and cancel alike).
  - `SolaxCloudClient.setSelfUse` answers the `requestId` beside `result` (the whole answer is read); `requestStatus` takes
    `code` 10000 **or** `success: true` - the documentation shows the log answering `code: 0`. Status 1 offline - failed
    `INVERTER_UNAVAILABLE`, 2 / 5 - failed `DEVICE_FAILED`, both with nothing to set back (`restored_at` set at once); 6, or no
    4 within `delivery-timeout` (PT2M) - failed `DEVICE_FAILED` **with** the baseline set back (it may have been taken).
  - **One lane** (`InverterCommands.serially`, `OneAtATime` of the history, public since): a request and the pass of
    `ChargeWatch` never change a run at once. **At most one write a minute**, every attempt counted, a refused one
    included (`WRITE_TOO_SOON`). `ChargeWatch` every 10 s, bounded at 9 s - a pass cut during a write sends the baseline
    again a minute later (harmless); it asks the database only while `ChargeWatchFlag` is raised (a start, the pod start).
  - The HTTP start answers `202` once the command was sent (`state: requested`); the delivery and its failure come with the
    watch, not with the answer - a stubbed status 5 ends the run `failed` / `DEVICE_FAILED` (`ChargeWatchTest`). The body is
    JSON (`{}` for the defaults) - a request without a `Content-Type` is a 415.
  - The infos (Discord, never SMS for the manual charge): started when the inverter takes it, not started, ended once the
    baseline is set back. `battery_charge_run` (V11): one run without its end (partial unique index), source, target and
    the pair `ended_at` / `ended_by` checked (`BatteryChargeRunRepositoryTest` on PostgreSQL).
  - **The first real run** (0.12.0, 2026-11-03 13:00, the owner watching SolaxCloud, the battery at 7 %): the charge to 20 %
    in a 15 min window **ran within about 12 s at 5.1 kW**; the SolaX cloud answered the result of the command
    (`listByCondition`) **10403** - refused to the application of the owner - so 0.12.0 saw no status 4, ended the run after
    2 min as failed and set the baseline back: the charge **stopped within about 20 s** and the remote settings showed the
    baseline again (00:00 - 00:00 force charge, 00:00 - 23:59 discharge, period 2 off). Since then (owner, 2026-11-03) a
    charge counts as carried out also once **the battery charges and the 3EM imports at `charging-above-watts` (1 kW) or
    more** - the panels never make the grid import, so a PV charge is not taken for it; the refused result is one WARN an
    hour (`FailureLog`).
  - **The second real run** (0.12.1, 2026-11-03 13:41, the owner watching): to 12 % in a 30 min window - **seen as charging
    after 12 s** (5.08 kW, the battery and the import of the 3EM), told on Discord; cancelled by `DELETE` at 10 % (the owner
    wanted the battery at 10 %, it sat at 7 %): the baseline sent at once, **the charge stopped within 13 s**, the run
    `ended` / `cancel`. **What the inverter does after a window on its own is not relied on**: every end - target,
    window, cancel, a failure that may have been taken - sets the baseline back (owner, 2026-11-03), and the baseline stops
    a charge within 13 - 20 s (both runs).
  - Why the battery sits at 7 % below Min SOC 10 %: the baseline has no charge window, so "Charge Battery To 10 %" never
    acts (the reading of 2026-11-03, not a fact of the documentation) - changing it is a change of the baseline, the owner's
    call; `energy.charge.baseline` follows it.
  - **Rehearsed** (2026-11-03): the released 0.11.0 image applied V1-V10 on a throwaway PostgreSQL with SSL, the new jar V11;
    a second open run refused by the index; the endpoints answered without a registry (`503 REGISTRY_UNAVAILABLE`) - no
    write reached the cloud. **The first real charge is run with the owner watching SolaxCloud** (the DoD): the behaviour of
    the inverter after the window and the baseline go into this section.
- **The automatic charge before a planned outage** (HAS-338, package `automation`) - what is easy to break:
  - **Only the planned outages of the street** (owner, 2026-11-03 - the ones told by SMS); a failure or the town alone never
    charges. The switch is off by default (`energy_automation`, V12, one row the migration inserts - a database without it
    is a failed read, never a default); turning it off cancels no charge running.
  - `AutomationWatch` - a pass a minute, bounded at 50 s: the next planned outage of the street, still ahead, not skipped,
    and the SOC (`ChargeService.power` - the dongle, the SolaX cloud while it is stale) give `AutomationRules.plannedStart`
    (the outage start less the SOC to the target of 26.5 kWh at the charge power, minutes up, less the margin), held in
    `AutomationPlan` for `GET /battery/charge` and `/outages/planned` whether the switch is on or not. With the switch on and
    the planned start reached, `ChargeService.startBefore` starts the charge of HAS-336 with source `automation` until the
    outage starts, linked to it (`battery_charge_run.planned_outage_id`); `planned_outage.charge_run_id` is the same link
    for reading - the latest run. The start is an info by SMS; a manual run going on is left alone (one INFO).
  - **A failed run is tried again** (HAS-478; until 0.21.1 a run of an outage was never followed by a second one, a
    failed one included - a refused start left the battery uncharged with a word on Discord only). `AutomationRules.attemptsOf`
    (pure) reads the runs of the outage - one query a pass, `findOfOutage`: those linked to its row and, through the run a
    twin row carried (HAS-477), every run of that closed twin, so the attempts are counted per outage, not per row
    (the /code-review of HAS-478) - and those runs are **taken over by the row** in the same pass (`adopt`, in the lane of
    the charges; a failure ends the pass before anything starts): once the row has a run of its own, `charge_run_id` no
    longer leads to its twin, and the cancel of a taken-over run skips the row that lives - `charge_run_id` is therefore kept on the latest run by the pass itself (`linkLatest`),
    a run the cloud refused included: a run going on - nothing; one that ended by its target, its window or **a cancel - never another**;
    only failed ones - the next after `energy.automation.retry-every` (PT5M, 1 - 30 min, a bare number minutes) from the
    end of the last, at most `max-attempts` (3, 1 - 5) runs an outage. A retry is a plain start: its SMS is the start
    SMS, its window ends at the outage, and it comes only while the planned start is reached and the SOC below the target.
  - **The texts** (`publishAlertSms`, each once an outage): the first failed run (the outage, the reason code, that it
    is tried again) and the give-up once the attempts are used up ("charge it by hand") - with one attempt configured only
    the give-up. They are read from the stored runs, so a start the cloud refused is told with the pass after it, not in
    it; **told once by the id of the run**, so a row that goes on under a twin repeats nothing. **A restart repeats
    neither**: a failure that ended before the pod started (`since`, set at `@PostConstruct` - the charge watch ends runs
    before the first pass here) is taken for told by the pod before - which also loses a text whose failure ended in the
    last minute of that pod (accepted, as the summary does for its day). **The SOC not known is texted only once the
    latest planned start is reached** (`AutomationRules.latestStart` - that of an empty battery): an outage weeks ahead
    and a stale reading are nobody's SMS. A start refused before a run was made (the registry not read, a target below
    the reserve) is texted once too - Discord only before; those use no attempt and are tried with every pass.
    **Not told**: a next attempt that is due but cannot start - the failed run still being set back (`CHARGE_IN_PROGRESS`,
    one INFO), the frequency off, the outage begun before the attempts were used up - ends without a give-up text; the
    first-failure text is then the last word. `ChargeWatch` and the manual charge keep their notices on Discord.
  - The cancel of an automatic run (`DELETE /battery/charge`) skips its outage (`skip_automation`); the panel skips or allows
    one ahead with `PUT /outages/planned/{id}/skip` / `unskip` (`NOT_FOUND_PLANNED_OUTAGE` for one not announced).
  - **One lane for planned_outage** (`OutageLane`): the pass of `PlannedOutageWatch` saves whole rows read a moment before,
    so the skip and the run link are their own `UPDATE` statements run in the same lane. The lane of the charge may call it,
    never the other way round.
  - **Rehearsed** (2026-11-03): the released 0.12.1 image applied V1-V11 on a throwaway PostgreSQL with SSL, the new jar V12:
    the settings answered off / 100 % / 5 kW / 60 min, a change taken and one out of bounds refused, a skip of an unknown
    outage 404. The dry run of the DoD is `AutomationWatchTest`: a fake outage, the stubbed cloud, the clock at the planned
    start - the command sent once.
- **The battery reserve** (HAS-494, epic HAS-493, package `charge`) - what is easy to break:
  - **The reserve is the Back Up work mode** (`batch_set_peace_mode`, owner 2026-11-24 evening): the first real write
    as the floor of Self Use (23:09) charged the battery from the grid at 5.09 kW, but the remote settings showed **Min SoC
    10** with "Charge Battery To" 80 - the floor of Self Use is not taken through the API (the same at 20 % that morning),
    so after the charge the house would have used the battery again. Back Up takes **the same body** (the documentation,
    read 2026-11-24: `snList`, `businessType`, `minSoc`, `chargeFromGridEnable`, `chargeUpperSoc` required, the windows
    optional): `minSoc` and `chargeUpperSoc` at the level, `chargeFromGridEnable` 1, **no charge window (00:00 - 00:00)
    since HAS-586** (00:00 - 23:59 before - it kept the battery full, below), the discharge window of the baseline, period 2
    off (`SelfUseCommand.standing`, pinned whole). `InverterCommands.restore`
    sends it as Back Up while a reserve holds, as Self Use for the baseline; a charge of a run stays Self Use and its end
    sets the reserve back in Back Up. In EPS the inverter uses its own EPS Min SOC, which the API does not write - read it
    in SolaxCloud.
  - **`SelfUseBase` is the standing Self Use**: the baseline of the owner, or the reserve while it holds
    (`ReserveRules.inForce` - switched on and its `until` not reached). Every write of the service that is not a charge
    writes it: **the end of every charge sets the reserve back, not the baseline**, and a charge keeps its floor
    (`minSoc` of the base). A charge to a target below the reserve is `INVALID_CHARGE` - the inverter would hold the
    floor above the target.
  - `energy_reserve` (V16): one row the migration inserts (off, 80 %, `none`) - a database without it is a failed read,
    never a default. The API reads none of the settings of the inverter, so **the row is the truth and nothing is written
    at a pod start**: `write_outcome` `none` (never written by the service - the inverter runs what the owner set) is not
    due; `pending` is written, `failed` again after `ReserveRules.RETRY_AFTER` (10 min); `sent` is followed as a charge
    is - `requestStatus` within `delivery-timeout`, 4 `taken`, 1 / 2 / 5 / 6 `failed`; after the timeout it stays `sent`
    (the cloud refuses the result to the application of the owner, 10403 - one WARN an hour).
  - **One lane with the charges**: `PUT /battery/reserve`, `ReserveWatch` (a pass a minute, bounded at 50 s) and the
    end of a charge run in `InverterCommands.serially`; at most one write a minute counts the reserve too. A change while
    a charge is open or being ended is stored as `pending` and written by the end of the run (`ReserveService.writtenByCharge`);
    a change within the minute of the last write waits for the next pass. A registry not read yet leaves it `pending`;
    no SOLAX with a serial number in it is a failed write. Only the command decides a failure: a database failure after a
    sent command reaches the pass, so a command the inverter took is never told as not written.
  - The notices (Discord, never SMS): a write not taken - one alert, then quiet while it is retried; written again -
    one info; a reserve set `until` a time ended - one info, the baseline written.
  - **The first real writes** (2026-11-24 / 25, the owner watching SolaxCloud and the application). **The write sets
    Charge Battery To, never the Min SoC of Back Up**, and **the inverter pulls its Min SoC down to Charge Battery To,
    never up** - proven by six writes read back from the dongle: 80 from Self Use left Min SoC at 30; 75 with Min SoC 80
    set by hand gave 75 / 75; 85 gave Charge Battery To 85 and left 75; 75 gave 75 / 75; 80 at a battery of 85 % gave
    Charge Battery To 80 and left 75. So **the floor is raised only by the owner by hand** (the Back Up window of
    SolaxCloud or the application), and **a reserve lowered and raised again leaves the floor at the lower level** - told
    since HAS-518 (the section below). Self Use is not affected: every return showed its Min SoC 10 again. Seen besides: the charge from
    the grid at 5.09 kW at 23:09, 84 % and idle on the grid the next morning; switched off at 10:55 - Self Use back within
    17 s (the battery discharging 1 kW into the house); switched on at 10:56 - idle again. **Not seen yet** (2026-11-25): the top-up
    from the panels above the reserve and its use back down to it - with the all-day charge window it never came (HAS-586,
    below); without the window the use back down to the floor was seen on 2026-11-30 / 12-01 and in the first write of
    HAS-586. A sunny day above the reserve and back to the floor after sunset is a DoD of HAS-586, left to a real day.
  - **"The API reads none of the settings" is the Open API** (its documentation read whole on 2026-11-25: no read of a
    work mode nor of Min SoC; `deviceWorkingMode` is the EV charger's, `query_tou_set` the TOU plan). **The dongle answers
    them locally**: `optType=ReadSetData` beside `ReadRealTimeData` (the same `pwd`) gives a bare array of 493 numbers,
    steady between reads but for positions 1 and 2. **Pinned by the writes above: 146 is the Min SoC of Back Up, 148 its
    Charge Battery To.** Seen, not pinned: 71 was 161 in Back Up and 160 in Self Use, 151 was 15127 (23:59 as
    minute * 256 + hour) in Back Up and 0 in Self Use, 144 followed Charge Battery To of Self Use. The work mode was pinned
    on 2026-11-26 and the settings are read since HAS-518 - the section below.
  - **The charge window kept the battery full** (HAS-586): with the reserve in force and the forced charge window
    00:00 - 23:59 the inverter never discharged the battery above its Min SoC - the PV topped it to 100 % and it stayed
    there while the house imported 2 - 4 kW (2026-11-29, and from 2026-12-01 21:36); with the window off (151 = 0,
    2026-11-30 12:50 to 2026-12-01 21:36, not set by the service) it discharged after sunset down to the floor and
    stopped there. **The first write without the window** (2026-12-08 15:09, the owner watching, `batch_set_peace_mode`
    with the body of the reserve at 80 % and `chargeEndTimePeriod1` 00:00, sent by hand through `solax-api.sh`): the
    cloud answered `code` 10000, status 3; read back from the dongle 20 s later **71 = 161 (Back Up), 146 = 80, 148 = 80,
    151 = 0** (150, the start of the window, 0 before and after; 152 / 153 the discharge window 00:00 / 23:59). Before it
    the battery sat at 95 % idle; 16 s after it **discharged 1.66 kW into the house, the grid near zero**. So the window,
    not Back Up itself, held the battery full: the reserve is written without it since HAS-586 and the top-up from the
    grid below the reserve is the service's own (the section of HAS-586 below).
  - **Other ways to the Min SoC, none tried** (searched 2026-11-25): the community integrations of the Open API send the
    body this service sends; SolaX says a Min SoC is taken only at least 2 % below the charge of the battery - 80 at 85 %
    was still not taken, so that is not the cause here. The dongle is reported to take writes (`optType=setReg`) and the
    inverter has a Modbus register of the Back Up Min SoC - both are writes straight to the inverter, the owner's call.
- **The settings of the SOLAX and a reserve it does not hold** (HAS-518, packages `solax` and `charge`) - what is easy to
  break:
  - **The map of `ReadSetData`** (`SetData`, pinned by `SetDataTest` on `src/test/resources/solax-settings/` - answers of
    the real dongle, bare arrays of numbers with nothing of the house in them): **71 the work mode - 160 Self Use, 161
    Back Up, 164 Feed-in Priority** (pinned with the owner on 2026-11-26: Back Up to Feed-in Priority in the SolaX
    application and back, a read after each; Self Use seen on 2026-11-25), **146 the Min SoC of Back Up, 148 its Charge
    Battery To**. Any other code of 71 is `WorkMode.OTHER` (`other` on the wire, logged with its code) - certainly not Back
    Up, never taken for one of the three; Manual, TOU and Peak Shaving were never switched on. **An array that is not 493
    numbers is a failed read**, never the same indexes of another firmware; a percentage outside 0 - 100 is not known.
    Seen, not read: 344 went 10 to 11 with the change to Feed-in Priority (the Min SOC its screen showed, nobody set it)
    and stayed 11 back in Back Up - the application seems to send the settings of a mode with the change; the Back Up
    percentages survived both changes (75 / 80).
  - `SolaxClient.readSetData` - the same address and `pwd` as the real-time read; **the two reads of the dongle go one
    after the other** (`OneAtATime` inside the client - two readers on their own schedules, a small device).
  - `SolaxSettingsReader` - a pass every 10 s (bounded at 9 s) that asks the dongle only when due: none yet, the last
    attempt `energy.solax.settings.interval` (PT5M) ago, or a write of the service `after-write` (PT20S) ago and not read
    since - `InverterCommands.write` notes every command the cloud took on `SolaxSettingsTracker`. An attempt counts
    whether it succeeded, so a silent dongle is asked every interval; one WARN an hour per kind (`FailureLog`). A pass
    cut off by its bound while it waited behind the real-time read is no attempt (`doOnCancel`) - the read after a write
    is not lost. `stale-after` is at least twice the interval (checked at the start).
    `SolaxSettingsTracker.current()` answers the settings only for `stale-after` (PT15M) - three failed reads make them
    not known, never the settings of an hour ago.
  - **The API**: `inverter {workMode, minSoc, chargeTo, readAt}` (and `chargeWindowEnd` since HAS-586) in `GET /battery/reserve` and `GET /status`, left out
    while not known; `floorBelowLevel` of the reserve - `false` without a reserve in force, `null` (left out) while it
    holds and the Min SoC is not known. It compares the Min SoC alone; the work mode is beside it in `inverter` - the
    contract of the dashboard task HAS-519.
  - `ReserveFloorRules` (pure, the words pinned whole by `ReserveFloorRulesTest`) and `ReserveFloorWatch` (every minute,
    bounded at 50 s, reads only - outside the lane of the commands, its three queries one after the other): the reserve
    in force with the inverter out of Back Up, or its Min SoC below the level, in every pass for
    `energy.charge.floor.warn-after` (PT10M) is one warning (`publishReminder` - level warn, no SMS), a reminder every
    `reminder-every` (PT1H), an info once it holds again or the reserve is switched off. **Not judged** - the count
    starts anew, an open episode stays and is not reminded: the settings not known, a write of the reserve `pending` or
    `failed` (the reserve tells that itself), `none`, and **a charge open or being ended** (the inverter runs its Self Use
    until the end writes the reserve back - without this every charge longer than ten minutes would warn). **Settings
    read before the last write of the standing work mode are not judged either** (`write_attempted_at` of the reserve,
    the /code-review of HAS-518): with the read after a write failing, the mode from before it stayed "fresh" for a
    quarter of an hour and would have warned of a Self Use the inverter had left.
  - Known and left: an episode open while nothing is judged for long (a Back Up Min SoC the dongle answers out of
    0 - 100, a write that stays `failed`) stays open without a reminder; a save that committed but answered an error
    makes the next pass fail on the unique index until a restart - as in `FrequencyWatch`, which this copies.
  - `source_alert` kind `reserve`, source `solax` (V20), **the table follows the broker** as the frequency watch: a row
    only once its notice was published, a told row the database did not take held and stored first by the next pass. A
    new kind reaches `GET /alerts` by itself - the dashboard prints it as it comes until HAS-519 words it.
  - **Seen on the real inverter** (2026-11-26, 0.22.0 running, the reads by hand): Back Up 75 / 80 before, Feed-in
    Priority at 09:06 (71 = 164), Back Up again at 09:12 with the Min SoC set to 80 by the owner (146 = 80). **The
    warning and its return on a real mismatch** (0.23.0, the same day): the reserve set to 75 % at 09:55 and back to
    80 % at 09:56 from the dashboard - the reads 27 s and 23 s after the writes showed 75 / 75, then Min SoC 75 with
    Charge Battery To 80; the first judged pass at 09:57, the warning on Discord at 10:07:11 and the episode in
    `GET /alerts`; the owner set Min SoC to 80 in the SolaX application, read at 10:16:47, the info of the return at
    10:17:12.
- **The battery below its reserve** (HAS-495, epic HAS-493, package `charge`) - what is easy to break:
  - **The state of charge against the reserve, beside the settings of HAS-518**: the settings say what the inverter was
    told, the battery whether it does it - a floor the inverter ignores, or settings not known while the battery runs
    down. `ReserveSocRules` (pure, the words pinned whole by `ReserveSocRulesTest`) and `ReserveSocWatch` (every minute,
    bounded at 50 s, reads only - outside the lane of the commands, its queries one after the other): the battery below
    the level less `energy.charge.soc.tolerance` (5 %) **and not charging** (`BatteryDirection.of` its power, the dead
    band of the dashboard) in every pass for `warn-after` (PT30M) is one warning (`publishReminder` - level warn, no
    SMS), a reminder every `reminder-every` (PT1H), an info once it is back at the level less the tolerance or the
    reserve is switched off.
  - **Not judged** - the count starts anew, an open episode stays and is not reminded: **an outage of the grid** (an open
    `grid_outage` - in EPS the drop is the purpose), a charge open or being ended, a write of the reserve not `sent` or
    `taken` (`none`, `pending`, `failed` - the reserve tells that itself), **an episode of the floor open** (source
    `solax` - a reserve raised above the Min SoC of the inverter idles the battery below it, one cause told once, by the
    floor; the /code-review of HAS-495), the battery stale or without a SOC, and **the
    battery below the reserve but charging** - a reserve switched on below its level is brought up from the grid by the
    inverter, at 5 kW about three hours from 20 to 80 %, and must not warn. Charging below the reserve neither reminds
    nor closes an open episode; it closes once the battery is back.
  - `source_alert` kind `reserve`, **source `battery`** (V21 - the task planned V17 and the kind before HAS-518 took
    both; the source keeps the two episodes apart, one open row each by the unique index of V6), the table follows the
    broker as in `ReserveFloorWatch`, which this copies.
  - **The API**: `held` in `GET /battery/reserve` - true at the level less the tolerance or above, false below it (also
    in an outage, where using it is the purpose), left out without a reserve in force or while the SOC is not known; a
    battery that cannot be read leaves it out and never fails the answer. `ReserveService` reads the battery for it
    (`BatteryService`, the dongle or the SolaX cloud standing for it).
  - **Proven by a real event, never staged** (DoD): not seen yet.
- **The reserve without its charge window and the top-up of the service** (HAS-586, epic HAS-493, packages `charge` and
  `solax`) - what is easy to break:
  - **The reserve is written without a charge window** (`SelfUseCommand.standing`, pinned whole by `SelfUseCommandTest`):
    the inverter holds the floor in Back Up, the panels charge the battery above it and the house uses it back down to it.
    The price: **the inverter never charges up to the floor from the grid any more** - a battery that drifted below the
    level stays there, so the service tops it up itself. A charge of a run is unchanged (its own window, Self Use).
  - `ReserveTopUpRules` (pure, `ReserveTopUpRulesTest`) and `ReserveTopUpWatch` (every minute, bounded at 50 s, its reads one
    after the other): the reserve in force, its last write `sent` or `taken`, the grid `present` as the SOLAX sees it (an
    outage or a grid not known - none), the frequency not off its band (`FrequencyState` - the inverter does not connect to
    a generator), no charge open or being ended, **no floor episode of HAS-518 open** (a Min SoC below the level would let
    the battery fall back after every top-up - a charge from the grid each time) and a fresh SOC below the level less
    `energy.charge.soc.tolerance` (5 %) in every pass for `energy.charge.top-up.after` (PT10M, 1 min - 2 h) - then
    `ChargeService.startTopUp`: a run of HAS-336 to the level with **source `reserve`** (V28 widens
    `battery_charge_run_source_check`), in the lane of the charges, followed by `ChargeWatch`, its start and end told on
    Discord as any charge (never SMS), its end writing the reserve back. The API refuses `source=reserve` (`INVALID_CHARGE`):
    `ChargeRules.check` takes only dashboard / automation, the private start checks the target alone.
  - **Never a loop**: the newest run a top-up that did not end by its target (failed, cancelled, its window over) waits `retry-after` (PT30M, 5 min - 6 h) from its
    end (the count goes on, nothing starts); a start refused for a moment (`WRITE_TOO_SOON`, `CHARGE_IN_PROGRESS`,
    `TARGET_REACHED`) is tried with the next pass; any other refusal (the cloud refused - a failed run -, the registry, the
    SOC) is a WARN, one info on Discord ("Battery top-up to the reserve of 80 % not started at 70 %: ... - tried again at
    14:45.") and the same pause, in memory. A cancel of a top-up by `DELETE /battery/charge` pauses the next too. A restart
    counts anew.
  - `ReserveSocWatch` stays quiet during the top-up - it is a charge, so not judged (`ReserveSocWatchTest`); the warning
    of HAS-495 (30 min) comes only when the top-up did not bring the battery back.
  - **Position 151 of `ReadSetData`** (`SetData`, `SetDataTest` on `2026-12-08-back-up-no-window.json` - the answer after the
    first write, 151 the only position that changed besides 1 and 2): the end of the forced charge window, minute * 256 +
    hour, a word that is no time of a day not known. `chargeWindowEnd` (`HH:mm`, 00:00 without a window) in `inverter` of
    `GET /battery/reserve` and `/status`, left out while not known. Whether Self Use and Back Up share one window is not
    known (0 in the Self Use sample with the baseline, which has none) - it is judged only beside Back Up.
  - `ReserveFloorRules`: the reserve in force, Back Up, the floor held but **the window on** is `WRONG` for `warn-after` - the
    same warning, the floor told first when both hold, its words pinned whole ("The battery of the reserve of 80 % is never
    used above it: the Back Up mode of the SOLAX charges from the grid until 23:59 ..."); the return says "no charge
    window". A window not known is no warning.
  - **Rehearsed** (2026-12-08): the released 0.32.0 image applied V1-V27 on a throwaway PostgreSQL with SSL, a dashboard run
    inserted, the new jar V28: a `reserve` run stored and served by `GET /battery/charge/runs` beside the old one, an
    unknown source still refused.
  - **Proven by a real event, never staged** (DoD): the sunny day (the battery above the reserve by the PV, used back down
    after sunset) and the top-up from the grid (the next real event that leaves the battery below the reserve) - not seen
    yet.
- **The load shedding during an outage of the grid** (HAS-523, epic HAS-520, package `shedding`) - what is easy to
  break:
  - **The state only - nothing is switched yet**: the plugs (HAS-524), the household messages (HAS-525), aircon-service
    and the dashboard follow `LoadSheddingWatch.current()` (`Shedding`: active, since, endsAt) and `GET /status.shedding`.
  - **The grid is the SOLAX's alone**, as `GET /status` answers it (`GridOutageService.grid()`: two readings in a row
    decide; a silent SOLAX is not known). `SheddingRules` (pure, `SheddingRulesTest`): **on at once** with the grid lost
    and the switch on (owner, 2026-11-28 - not below a threshold of the battery); **over** once the grid is back without
    a break for `energy.shedding.stable-after` (PT10M, 1 - 60 min, a bare number minutes), counted from the return, anew
    after every loss - the frequency not judged (a generator of Tauron is the grid) - or at once with the switch off. A
    grid not known never starts it and, while it lasts, neither counts as back nor as lost. After a pod start the return
    is counted from the first two readings (the grid watch knows no earlier return), so a restart may lengthen it by its
    downtime.
  - `LoadSheddingWatch` (every 15 s, 5 s after the grid watch's first pass, bounded at 14 s) runs them **memory first** as
    `GridOutageWatch`: nothing before the open episode and the switch were read (a failed read tried again next pass),
    then the decision held, then the rows stored. In an outage the internet may be down with the grid, so **the rows the
    database does not take wait in a list, the oldest first, one an episode** (`SheddingState.unsaved`; the
    /code-review of HAS-523): the end of an episode is stored before the start of the next, and a row waiting behind
    one of its episode just stored takes its id - an update, never a second row. The first refused save ends the pass;
    the rest is tried in order with the next one.
  - **The switch** is `energy_automation.load_shedding` (V22, **on by default** - owner, 2026-11-25), written alone by
    `PUT /automation/shedding` `{"enabled": true|false}` (`INVALID_AUTOMATION` without it) so the `PUT /automation` of the
    dashboard keeps its four fields; `GET /automation` answers `loadShedding`. Once stored it is held by the watch at once
    (`switched`, kept apart from the decision - a pass in flight never undoes it; set before the first read it wins
    over the stored value). Off ends an episode with the next pass (`ended_by` `switch`).
  - `load_shedding` (V22): one row an episode, at most one open (partial unique index `load_shedding_one_open`), `ended_at`
    and `ended_by` (`grid` / `switch`) together (`LoadSheddingRepositoryTest` on PostgreSQL).
  - `GET /status.shedding`: `active` always written, `since` and `endsAt` (the return plus the stable time) left out when
    none; the whole object left out until it was read after a start. Known and left (the /code-review of HAS-523):
    `endsAt` stays as it was while the SOLAX goes silent after a return, so it may lie in the past while active; a save
    that committed but answered an error leaves the open episode without its id and the next insert fails on the unique
    index until a restart - as in `FrequencyWatch`.
  - **Rehearsed** (2026-11-28): the released 0.24.0 image applied V1-V21 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), an open `grid_outage` row stored, the new jar V22: the switch on, the outage "still
    open", the load shedding on 25 s after the start and its row stored; a restart logged "still on" and stored no second
    row; `PUT /automation` with its four fields kept the switch, `PUT /automation/shedding {}` answered 400
    `INVALID_AUTOMATION`, `{"enabled": false}` ended the episode with the next pass (`ended_by` `switch`), `/status`
    answered `{"active": false}`; a second open row refused by the index.
  - Proven by a real outage only (owner rule: no grid cut on purpose): the state seen on it and its end 10 minutes after
    the return.
- **The plugs of the load shedding** (HAS-524, epic HAS-520, package `shedding.plug`) - what is easy to break:
  - **The plugs are the manifest's, not the registry's** (as the plugs of aircon-service): `energy.shedding.plugs` of
    `application.yaml` holds the names (those of `devices.md`), the generation and the rule; the addresses are nine
    variables of the manifest (`plug-<name>-address`, required - `cholewa.required-properties` by the index of the list, so
    **a plug added or moved in the list moves the index of its required property too**, pinned by
    `EnergyServiceApplicationTest`). A list given by another source replaces the one of the yaml whole.
  - **The list of the owner** (2026-11-28): at once - KETTLE, IRON, SAUNA PREHEAT, SANCTUM HEATER (no service drives it
    since heating-service 1.21.0, HAS-388: sanctum is heated by its air conditioner, the plug is switched only by hand);
    when idle - COFFEE 5 W / 5 min, THERMOMIX 5 W / 5 min, WASHING MACHINE 5 W / 15 min, DRYER MACHINE 5 W / 5 min,
    DISHWASHER 5 W / 10 min (the three appliances by their `ApplianceSettings` of the registry: `idleBelowWatts` and
    `finishedAfterMinutes`). Pinned by `PlugsPropertiesTest`. THERMOMIX 5 min since HAS-581 (owner, 2026-12-03: in the
    short outage of that day it waited its 10 minutes and was cut seconds before the end - now like the coffee machine).
    **SAUNA PREHEAT has a second writer since 2026-12-10, sauna-service 0.5.0 (HAS-595)**: the preheat of the sauna
    switches it on with a safety timer (`toggle_after` 2 h 15 min) and off. Switching it back on after an outage is a
    `Switch.Set` without a timer, so the guard of sauna-service switches off a plug drawing above 100 W with no timer and
    no preheat of its own (the plug feeds only the fan heater since HAS-613; the sauna camera it also fed until 2026-12-20 is on a socket of its own). How the load shedding and the preheat work
    together comes with HAS-596.
  - `PlugRules` (pure, `PlugRulesTest`): while active a plug read off for the first time is `off before` and never
    switched; one on is cut at once, or `waiting` until its draw stays below its threshold for its idle time without a
    break (a reading at the threshold or without a valid draw counts anew - a Gen1 meter answering `is_valid: false` keeps
    the plug waiting, never guessed); a plug the service cut, or one waiting, that somebody switched is `by hand` and left
    alone. After the end every plug the service cut is switched on - one somebody switched on meanwhile is left - and
    everything else is forgotten (`none`). A plug still cut when a new episode starts stays the service's.
  - **An off is held as `cutting` before it is sent**: an off that timed out, or a pass cut off by its bound while the off
    was on its way, is settled by the next read - off is `cut` (it was taken), never `off before`. **A command is one
    call, never retried in it**; one the plug did not confirm is sent again only once a read shows it was not taken, and
    not before `command-again-after` (PT1M, 30 s - 10 min, a bare number seconds) - the reading of "never retried" of the
    task: no blind repeat of a call that may have been carried out. Known: an off that failed holds back the restore of
    its plug for up to that time when the end comes before the next read.
  - `SheddingPlugWatch` - every 30 s (30 s after the start), bounded at 28 s (a Gen1 read is two calls - `/meter/0` only
    for a when-idle plug - then a command, 8 s each at most), the plugs at once, each its own calls and failure
    (`FailureLog` a plug). Nothing before `LoadSheddingWatch.current()` is known and the states were read from
    `shedding_plug`; no plug is read while the load shedding is off and nothing is left to give back. **Memory first** as
    the grid watch: a state held at once, its row stored after (`shedding_plug`, an upsert by the name, V23), every command
    with its outcome in `shedding_plug_command` (at most 500 waiting in memory, the oldest dropped with a WARN). **The
    limit**: a restart while the database cannot be reached - the internet down with the grid - loses which plugs were
    cut; read off after the restart they are `off before` and stay off after the end (the /code-review of HAS-524,
    accepted as the memory-first trade-off).
  - Switching only the output keeps a plug that is a BLE / BTHome gateway working as one (THERMOMIX holds the PIRs of the
    living room and the kitchen). **appliance-service** reads only `/meter/0` of its three plugs: a cut plug reads 0 W -
    idle, no alert and no cycle - and the cut comes only after the end of a cycle by the same thresholds.
  - **A plug that came back on by its own power-on** (HAS-568, after 2026-11-30: a power loss of the whole house during an
    outage restarted the plugs, some came back on by their power-on default and COFFEE and DRYER MACHINE were read as
    switched by hand and left on while on battery). `PlugReading` carries the `source` of the switch and, of a Gen1, its
    `uptime`; `PlugRules.poweredOn`: a Gen2+ by `source` `init`, a Gen1 by an uptime shorter than the time since the plug
    was put in its state (`since`). Then `cut` is cut again (still the service's to give back), `cutting` is cut as
    before, `waiting` keeps waiting, `off before` - now read during the episode too (`needsRead`) - is switched off
    again and stays `off before` (`PlugRules.beforeCommand` keeps it out of `cutting`; an off it took counts its `since`
    anew and stores its row again, so a later hand switch of a Gen1 is not the same power-on); on with any other
    source - or none (`null` reads as by hand) - it is `by hand` as before. Each such off is logged at INFO with the
    source and the uptime read. **The Gen1 finding** (read on 2026-12-08, no restart forced): a Gen1 relay has no
    power-on source of its own - DRYER MACHINE (Plug S, firmware 1.14.0, `default_state: on`) restarted on 2026-12-07
    22:34 and read `source: input`, the word of its button; a Gen2+ switch reads `init` after a power-on (the
    documentation of Shelly - its plugs were switched by the service since the loss, so `HTTP_in` was read on them). So the Gen1 is read by `/status` (relay 0 and `uptime`, shelly-client 2.8.0) in place of
    `/relay/0`, a status without the output of relay 0 a failed call. **Known**: a Gen1 switched on by hand after its
    own restart, before the service read it, is taken for the power-on and cut once - the next hand switch counts.
    Proven by the next real whole-house power loss only (no staged test).
  - `GET /shedding`: the load shedding as `/status` answers it and every plug in the order of the list - `state` (`none`,
    `off before`, `waiting`, `cutting`, `cut`, `by hand`) with `since`, `reachable` always written (null before the first
    call), the last `power` / `readAt` and `idleSince` left out without one; both parts left out until read after a start.
    The running loads of the messages (HAS-525) are the `waiting` ones.
  - The first real command is checked on KETTLE with the owner (DoD); proven on a real outage only (owner rule).
- **The messages of the load shedding to the household** (HAS-525, epic HAS-520, package `shedding.plug`) - what is easy
  to break:
  - **Three events of `smart-home-sdk` 1.27.0**, the subject the SOLAX of the registry (the inverter that judges the grid;
    before the registry was read nothing is told - one WARN - and the messages wait), `devices` the names of the plugs
    (at most 20), `reminder` 0. notification-service texts the first two to the members at home and pushes all three; no
    second outage alert - the alert of the loss is `GridOutageWatch`'s.
  - `MessageRules` (pure, `MessageRulesTest`): **started** once an episode, only after a whole pass of the plugs decided
    every plug in it (`SheddingPlugWatch.decidedSince` - the start of the episode that pass saw), naming the plugs
    `cut` and `cutting`, sent even with none; **running** the `waiting` plugs, with the start and then each plug found
    waiting later (one unreachable at first), every plug once an episode; **over** once the episode ended and no plug is
    `cut` or `cutting`, or `OVER_AFTER` (5 min) after the end in any case, naming the plugs switched on again
    (`SheddingPlugWatch.restoredSince` - a plug of the service back to `none` after the end, in memory: a restart in
    between names none); never an end without its start told, never twice, and **never with the grid not back**: the
    end of an episode is seen with the grid of `GET /status` then (after a restart `ended_by` of its row), so the switch
    turned off in an outage tells nobody "the grid is back" while the house runs on the battery (the /code-review of
    HAS-525). A message not told holds back those behind it. Known and left (the same review): the start waits for a
    whole pass of the plugs, so a pass cut off by its bound every time would tell nothing - a Gen1 read and a command
    fit in 24 s of the 28.
  - `SheddingMessageWatch` - every 15 s (40 s after the start), bounded at 14 s, each message cut off after 6 s and
    swallowed (two fit the bound). **Only what the broker confirmed is told**: held in memory at once, its row of
    `load_shedding_message` (V24, insert only, the names one a line) stored after, a row the database does not take tried
    again with every pass. Nothing before the messages of the latest episode were read after a start
    (`findOfLatestEpisode`): a restart during the episode repeats nothing; after the end, an end not told is told if the
    episode (`load_shedding.ended_at`, or now while its row is not stored) ended within `LATE_AFTER` (1 h) - later the
    house was down and the household knows. A new episode while the end of the last was not told drops it (an INFO).
  - The end is seen by this watch up to 15 s after the load shedding watch, so `occurredAt` of `over` is that time; of
    `started` the start of the episode; of `running` the pass.
  - Proven by a real outage only (owner rule): the three messages seen on it.
  - **The oven** (HAS-564): one more load of **running**, named `OVEN` (`MessageRules.OVEN`, as the plugs are named by
    the manifest), from `OvenWatch.current()` - the reading of the episode going on, so an hours-old `working` never
    counts in a new one. Told once an episode, the first time it is read `working`: working at the start, it goes into
    the running message right after the start (never into the start itself, which names the plugs cut) - **the start
    waits for the first reading of the oven in the episode** (any state, `unknown` included), at most
    `MessageRules.OVEN_WAIT` (2 min) from the start of the episode: the oven is read once a minute and the plugs every
    30 s, so without the wait a working oven would be a second running message (a second SMS) a minute later. The
    price is the start told up to a minute later than before (two at most, a 429 or a cloud that does not answer). Never before
    the start, never after the end (`after` reads no oven); `idle`, `unknown` and not read tell nothing. Stored in
    `load_shedding_message` like a plug (`ToldEpisode.running`), so a restart repeats nothing. It counts within the 20
    names - beyond them it waits for the next pass. notification-service words it as it words a plug (`Wciąż pracuje:
    OVEN ...`) and needs no change; the recipients are those of HAS-525. Proven by a real outage only.
  - **A load cut after its work** (HAS-567, `smart-home-sdk` 1.30.0 `load shedding device cut`): a plug told in a
    running message of the episode and now `cut` - **the off confirmed; `cutting` is not enough** (a plug that stopped
    answering after its off is never told as cut, unlike the start, which names `cutting` too) - goes into one message
    with every plug cut in the same pass (`devices`, at most 20, `occurredAt` the pass, `reminder` 0), after the
    running message of that pass; every plug once an episode (`ToldEpisode.cut`). Never a plug cut at once (the start
    names it), one that went `by hand`, the oven (never cut) nor anything after the end. Stored as `cut` in
    `load_shedding_message` (V26 widens its check), so a restart repeats nothing. notification-service >= 0.19.0 words it
    on Discord only ("Wyłączone po zakończeniu pracy: ..."). **No rollback below 0.31.0 while a `cut` row is in the latest
    episode**: the older `ToldEpisode.of` refuses the row, the read after the start fails every pass and nothing more is
    told - delete those rows first. `ToldEpisode.told` and `SheddingMessage.wire` throw on an event that is not of the
    load shedding (no `default` that reads it as "over" any more). Proven by a real outage only.
- **The oven during the load shedding** (HAS-563, epic HAS-520, package `shedding.oven`; explored in HAS-528) - what is
  easy to break:
  - **The owner's decision (2026-11-30)**: the Electrolux EOB8S39WZ (3.5 kW) has no plug and none will be fitted; it is
    only read and the household told (HAS-564) - **never stopped**: `ElectroluxClient` has no command at all (no
    `PUT /command`, no STOPRESET), pinned by `ElectroluxClientTest`. There is no lock and no power reading in the cloud.
  - **The tokens rotate**: `POST /api/v1/token/refresh {"refreshToken"}` answers a new pair (`accessToken`,
    `refreshToken`, `expiresIn` in seconds - 43200 in the reference) and the refresh token sent is dead. `ElectroluxTokens`
    holds the new pair at once and stores it in `electrolux_token` (V25, one row, an upsert) **before** its access token is
    handed out; a pair the database did not take is stored with the next need, never refreshed over. The table is read
    once after a start; while it is empty the refresh token of the secret (`electrolux-refresh-token`) is exchanged - so
    the secret holds a dead token after the first refresh, by design. The access token is refreshed 5 min before it
    lapses (on need), the pair once a day by the keeper (every hour, 1 min after the start, bounded at 50 s) so that the
    refresh token does not lapse between outages. One refresh at a time (a shared `Mono`, as the SolaX cloud).
  - **A refusal** (401 / 403 of the refresh - a 400 is a failure, the token may be live) reads the table again first -
    another instance on the same database (a run outside the cluster) may have rotated the pair under the pod: its pair is
    taken, its access token used while valid (a refresh would rotate it under the other again). Then the one of the secret once
    a pod when it differs - **the way back after the alert**: the owner takes a new token on developer.electrolux.one
    (Dashboard -> GET ACCESS TOKEN), puts its refresh token into the secret `energy` and restarts the pod. A refusal that
    stays is one alert on the technical channel an episode (until a refresh succeeds). A refresh that got no answer or a
    5xx is no alert (the internet may be down with the grid) - only the oven unknown.
  - `OvenWatch` - every 60 s (55 s after the start), bounded at 50 s, **only while `LoadSheddingWatch.current()` is
    active** (5000 calls a day on the free tier). `OvenRules` (pure): `connectionState` connected and
    `properties.reported.applianceState` RUNNING, PAUSED or DELAYED_START - `working` (RUNNING stays through the thermostat
    cycles), any other state `idle`, not connected or no state `unknown`; a 401 of the read takes a new access token and
    reads once more; a 429 skips the pass and keeps the reading; any other failure is `unknown` (one WARN an hour a kind,
    `FailureLog`). The reading belongs to its episode: it stays after the end with its time and is left out once another
    episode started, until the oven is read in it; a change of state is an INFO. A caller cut off during a refresh does
    not cancel it (`cache()` keeps the source running - pinned): the rotated pair is still stored.
  - `GET /shedding` answers `oven` (`state`, `checkedAt`), left out while the oven was not read since the start.
  - **Never in a log**: the refresh goes through a `WebClient` without the filter of Logbook
    (`ElectroluxClient.withoutLogbook` drops the `LogbookExchangeFilterFunction` cholewa-commons puts on the injected
    builder) - request and answer; the read is logged with `Authorization` (default filter) and `x-api-key`
    (`LogbookConfig`) masked, `accessToken` / `refreshToken` of a JSON body masked as well; pinned by
    `ElectroluxLogbookTest`. The entity, the pair and `OvenProperties` print no token or key.
  - The id of the oven has a colon (`999011524_00:...`): it is put into the path as it is (a variable of a URI template
    would send `%3A`).
  - The API key, the first refresh token (secret `energy`: `electrolux-api-key`, `electrolux-refresh-token`) and the
    oven (`oven-appliance-id`, the manifest) are required; the read-only helper of the exploration is
    `organization-repository/claude/scripts/electrolux-api.sh` (GET only).
  - **Rehearsed** (2026-11-30): the released 0.28.0 image applied V1-V24 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), an open `load_shedding` row inserted, the new jar V25 against a stub of the cloud
    (rotating tokens, a used one refused, access tokens of 6 min): the secret exchanged 55 s after the start, the oven read
    `working`, the pair rotated a minute later and stored; **after a restart the stored refresh token was used, not the
    secret** (dead by then); a reset of the stub (a new token in the secret) - the stored one refused, the secret tried once,
    no alert, the oven `idle`. No token or key in the log: the refresh not logged at all, the read with `Authorization` and
    `x-api-key` as XXX.
  - The first real read of the oven is checked with the owner (DoD) - the load shedding is not forced for it.
- **The planned outages of Tauron** (HAS-337, package `tauron`) - what is easy to break:
  - **The API** (the one of the Home Assistant integration Eales/tauron-dystrybucja, checked 2026-11-03): `cities?partName=`,
    `streets?partName=&ownerGAID=<the GAID of the town>` (not its OwnerGAID - that answers an empty list), `outages/address`
    with local `fromDate` / `toDate`; JSON sometimes as `text/plain` (read as text); `IdsWWW [0]` an address not served; times
    in UTC; `TypeId` 1 planned / 2 a failure (only while `IsActive`); `OutageId` shared by the days of one work - **an outage
    is its id and its start**. History is served only about three months back.
  - **The house has no address point** (checked 2026-11-03): Tauron answers its address with the list of the whole area
    (`OutageListType` 2, `AddressPoint` null, no outage with `AddressPointIds`) - so `AddressMatch` reads the words (owner,
    2026-11-03): the town and the street of the house named - `street`, the town alone - `town`, else not stored; words
    without case, diacritics or punctuation. The address is the manifest's (`tauron-city` / `-street` / `-house-no`,
    mandatory) and **in no repository** - the samples of `src/test/resources/tauron/` have invented names and no coordinates.
  - `PlannedOutageWatch` - **one pass a minute** (bounded at 50 s): the read every `interval` (PT1H, `lastReadAt` in memory),
    then the notices - so the two never write one row at once. The GAIDs resolved at the first read and kept; a failed read
    one WARN an hour (`FailureLog`), reads failing for `alert-after` (PT24H) an alert, their return an info (in memory: a
    restart counts anew); a database failure makes the next pass read again. **A told row the database does not take** is
    held in memory (`unsaved`) and stored first by the next pass, which does nothing else until it is - a notice is never told
    twice, an SMS every minute while the database is down would cost (a cut of the bound between the publish and the save
    is the one gap).
  - `AnnouncementRules` (pure): new - `new`; a new end of one of the street told before - `changed`; the same id at another
    start while the old one is gone - `moved` (the old closed as moved); a planned one ahead no longer announced - closed
    `cancelled`, told only for the street once it was told; anything else gone - `ended`, silently. **Gone means missed by
    two reads in a row** (the set of missed keys in memory, a restart counts anew), at once when it is over or moved - one
    empty answer of Tauron would otherwise cancel everything and announce it again an hour later.
  - **One outage announced twice is one row** (HAS-477, seen 2026-11-22: the outage of 22.11 under two `OutageId`s, the
    words differing only in whitespace): the announcements with the same start, end, kind and words - the words as
    `AddressMatch.words` reads them - are one outage (`AnnouncementRules.Twin`). The row already held stays, the older of
    two, and keeps its id; a twin never held is not stored. Two open rows stored before the rule: the older of those still announced under
    their id stays, the others - one no longer announced too - are closed as `ended` without a notice, their
    `charge_run_id` and `skip_automation` carried to the row kept, **which is saved first** (a pass cut between the two
    saves leaves two open rows for the next read, never a lost run); a row goes on under its twin **before any move is
    looked for**, so the order of the answer never makes it a moved one (both from the /code-review of HAS-477) - and `AutomationWatch`
    starts no run for a row that carries one (the run table still names the closed row). **The announcement a row is keyed
    by gone while its twin stays: the row takes the id of the twin** (decided in HAS-477, pinned by
    `AnnouncementRulesTest`) - at once, not after two missed reads, no notice; the partial unique index allows it, since no
    open row holds that key, and later reads and a move of the twin find the row by its id as any other. Not healed: a
    twin whose hours Tauron changed alone is a new outage until its other half follows (then the two rows are merged);
    the cancel of a run that names a closed twin row skips nothing. The next outage of the automation is ordered by its
    start, then its id, so two at one start are always the same one.
  - `NoticeRules` (pure): the planned outage of the street `new` / `changed` / `moved` by `publishAlertSms`, a failure of the
    street `publishAlert`, the town `publishInfo`, a cancellation `publishInfo` (owner, 2026-11-03: no SMS); the reminders by
    `publishReminderSms` the day before at `reminder-at` and `remind-before` the start, each only when the last notice came
    before its time; both due - the later one, both marked. **The table follows the broker**: `notice` cleared and
    `notified_at` set only once published.
  - `planned_outage` (V10): `notice`, `closed_as` and the pair `closed_at` / `closed_as` checked; at most one open row an
    id and a start (partial unique index, `PlannedOutageRepositoryTest` on PostgreSQL). `skip_automation` is for HAS-338.
  - The words of Tauron (Polish) close the first notice: an SMS with diacritics is UCS-2, about 67 characters a part.
  - **Rehearsed** (2026-11-03): the released 0.10.0 image applied V1-V9 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), the new jar V10 against the real API of Tauron: the address of the house resolved,
    nothing ahead in its town; then a street of a neighbouring town with a real announcement - both of its outages stored
    (one `street`, one `town`), the notices tried every minute while the broker was missing, `/outages/planned` answering
    them.
- **The daily energy summary** (HAS-339, package `summary`) - what is easy to break:
  - `SummaryService` reads what the API answers - "today" of `/flows`, each inverter of `/inverters` and the SOC of
    `/battery` while not stale, the buckets of `pv-power` since midnight averaged per hour (the peak; a history that
    cannot be read leaves it out with a WARN), the `silent` episodes of `source_alert` overlapping the day
    (`findOverlapping`), and the closed days of the month - one query after the other (pool 2). A source silent for more
    than half of the day so far is said instead of its numbers; the SOFAR is never `silent` (HAS-330), so it is only
    "not known" while stale.
  - **The month is the closed days plus today** when the grid of today is known and the meter was not silent - credited
    = exported x `energy.settlement.ratio`. Since HAS-562 the month comes from the settlement itself
    (`DaysService.balance` - every closed day ever, one query, the opening balance in it): what the storage covered of
    the imports, what was bought and what the storage still holds, in place of "balance = credited - imported"; a
    month the opening balance holds says them "not known".
  - `DaySummary` (pure, pinned whole by `DaySummaryTest`) words it - English, one embed, a value not known "not known",
    never 0. **The text is approved by the owner on a real message** (the DoD): a change of the words is a change of the test.
  - `SummaryWatch` - a pass a minute, bounded at 50 s: due from `energy.summary.time` (a whole minute, `SummaryPropertiesTest`)
    until published, a failure tried again with the next pass for an hour, then the day given up with a WARN. The day sent
    is in memory - **a start after the time takes today for sent**, so a restart never sends a day twice (and a pod down at
    21:30 sends nothing that day).
- **The irradiance forecast** (HAS-371, package `forecast`, the first step of the production forecast of HAS-370) - what is
  easy to break:
  - **The radiation of Open-Meteo is the mean of the hour BEFORE its time** ("averaged over the past hour", the docs read
    2026-11-03): the value at 11:00 covers 10:00 - 11:00, so `OpenMeteoClient` stores it at 10:00, the start of the hour -
    as the history and `energy_day` count hours. Checked on the rehearsal: the rows of 10:00 - 13:00 of 2026-11-04 equal
    the ISO answer of 11:00 - 14:00 to the tenth of a W/m2, both planes.
  - **The times are asked as unix seconds** (`timeformat=unixtime`) and turned into the house time by the client: the ISO
    times keep the offset of the moment of the request across a change of the clocks. On the night the clocks go back the
    two hours from 02:00 share one house time - the later one wins (both 0 at night; pinned by `OpenMeteoClientTest`). Seven
    days from today's midnight, so the last hour of the seventh day (23:00) is not in the answer.
  - **The model answers a radiation a little below 0 at night** (-1 W/m2 of `shortwave_radiation`, seen on the rehearsal) -
    read as 0; the temperature is taken as it comes. The checks of `pv_forecast` would refuse a negative radiation, and a
    refused row ends the rest of its plane for that fetch.
  - `ForecastFetch` - 10 s after the start and every `energy.forecast.interval` (PT1H, `timeUnit = MINUTES` like the
    readers), bounded at 5 min, the SOLAX plane then the SOFAR, each with its own `onErrorResume`. **Only the hours not yet
    started are written**, one statement a row (about 145 a plane), and the upsert of `PvForecastRepository` changes a row
    only while its hour is after the fetch: **what the forecast said before an hour is what the calibration of HAS-372
    compares** - never rewrite it. A failure is one WARN an hour a plane (`FailureLog`, one per plane), a store failure with
    the class only (never the statement or the row); `ForecastState` holds the last fetch and whether the last one failed.
    Nothing is published - a forecast is not a device of the house.
  - `pv_forecast` (V13): the key is the hour and the inverter (`solax` / `sofar`, checked) - Spring Data R2DBC does not map
    a composite key, hence the SQL of `PvForecastRepository`; `findBetween` orders by the hour, then the inverter (`sofar`
    first). Kept 60 days (`EnergyRetention`, after the readings).
  - The planes are the manifest's (`pv-solax-tilt` / `-azimuth` / `-peak-kwp` and the same for `sofar`, mandatory - the
    owner, 2026-11-03: SOLAX on the roof 35 degrees, SOFAR on the ground 37 degrees, both south, 8.24 and 5 kWp); not the
    registry. The coordinates are `energy.location.*`.
  - Logbook logs both answers whole every hour (about 10 kB each) - the org rule keeps full bodies.
  - **Rehearsed** (2026-11-03): the released 0.14.0 image applied V1-V12 on a throwaway PostgreSQL with SSL (a user with
    `USAGE, CREATE` on `public` only), the new jar V13 with the real Open-Meteo: 143 hours a plane stored, from the first hour
    not started to the end of the seventh day; the first run stopped at the -1 W/m2 of the model, which led to the rule above.
- **The judgement and the calibration of the forecast** (HAS-372, package `forecast`, `GET /forecast` - the contract of
  the dashboard task HAS-373) - what is easy to break:
  - `ForecastModel` (pure): the kWh of an hour = the peak power x the irradiance / 1000 x the ratio - the mean W/m2 of an
    hour is its Wh/m2, the peak power is rated at 1000 W/m2. **The ratio is never stored with the forecast**: applied on
    read, so a new calibration changes every answer (and `past`) at once.
  - `ForecastCalibration` runs **every hour** (5 min after the start), not once at 01:00 as the task said: `DayCloser`
    closes a day within the hour after 00:15 at no fixed minute, so a fixed time could run before it and lose a day. A pass
    makes a row of `pv_forecast_day` (V14) of every closed day of the window (`calibration-days`, 28) not there yet whose
    inverter has a production (`solax_yield` / `sofar_yield` - the PV yield of the day, not the AC output) and an
    irradiance for **every house time of the day**: 24, 23 when summer time starts, 24 when it ends too - the doubled
    02:00 is one row of `pv_forecast` (an elapsed-hours count would never match it and the day would be skipped every
    year). Then the ratio = the sum of the productions / the sum of the forecasts at 1.0, clamped 0.3 - 1.0; below
    `min-calibration-days` (5) the initial ratio, stored with 0 days. The upsert of `pv_forecast_calibration` changes a row
    only when the ratio or the days moved, so `calibrated_at` is when it last moved. A day in the window without a whole
    forecast is read again every pass (cheap; ends once the forecast is older than the window).
  - **GET /forecast reads the ratio from `pv_forecast_calibration`**, not from memory as the task said - a start then
    answers the calibrated ratio at once, not the initial one until the first pass.
  - A day an inverter was down or curtailed counts like any other, as the snow does (accepted, HAS-372); the clamp bounds it.
  - `ForecastRules` (pure): the reference is the mean `house_load` of the last seven closed days (`findTop7...`; the days
    without one left out, none - no coverage, no category, no outlook); the bands are exclusive below
    (`OutlookProperties`, validated ascending); `sunBackOn` the first fair or good day, `daysWithoutSun` the days before it
    - all seven when none is sunny. Words are composed by the dashboard.
  - `ForecastService`: four queries one after the other (the ratios, the forecast of seven days - one read covers the
    48 hours too, the last seven closed days, the last two calibrated days). Today counts all its stored hours, the ones
    gone included. `cloudCover` is the mean over the hours with some irradiance on the ground, `sunshineHours` the hours
    above 120 W/m2 on the ground (the WMO threshold of direct sunlight), both from the SOLAX rows (one sky). `fetchedAt`
    is the older fetch of the two planes in memory (`ForecastState`), so `stale` is true after a start until both fetched.
  - `OutlookProperties` binds the same prefix as `ForecastProperties`, each its own keys.
  - **Rehearsed** (2026-11-04): the released 0.15.0 image applied V1-V13 on a throwaway PostgreSQL with SSL, the new jar V14
    and fetched the real Open-Meteo: `GET /home/energy/forecast` answered seven days (44 kWh on the clear 5th at 0.8, 6 - 11
    on the cloudy days), 47 hours, the initial ratios, no category (no closed day in that database).
- **The grid frequency off its band** (HAS-503, package `frequency`) - what is easy to break:
  - **Why**: on 2026-11-24 Tauron fed the town from generators during a planned outage (seen on site by the owner); the
    house ran on 51.0 Hz all day while the continental grid held 50.01 Hz (Swissgrid), both inverters refused to connect
    (SOLAX run mode `waiting`, SOFAR `Recoverable Fault`), no charge from the grid ran - manual, the reserve or the
    inverter's own Back Up - and the outage watch saw the grid present: it judges the voltages only (they were normal).
    The switch to the generator was a few minutes without power between 07:00 and 08:00; two nodes of the cluster lost
    power with the house, so that outage was not stored (the known limit of HAS-334).
  - **The grid meter decides** (`FrequencyRules`, pure, pinned by `FrequencyRulesTest`): the frequency of its phase
    furthest from 50 Hz, as `GET /grid` answers it - the state in memory, so a stale meter (no reading for PT2M or off the
    broker) is not known and never decides: the counts start anew, an open episode stays open. The SOLAX frequency (word 6)
    is the second witness in the words only - it never opens nor closes an episode. Off - outside `energy.frequency.low` /
    `high` (49.8 / 50.2 Hz, the edges inside) - for `off-after` (PT2M) opens one, opened at the first off pass; inside for
    `back-after` (PT5M) closes it at the first pass back.
  - **The likely cause** is read only while the frequency is off: the planned outages of `planned_outage` going on now
    (town or street, planned or a failure) name a generator of Tauron; none - "a generator or a fault of the grid".
  - `FrequencyWatch` every 30 s, bounded at 25 s. **The table follows the broker** (as the production watch): a row only
    once its notice was published; a notice not published keeps the memory it was decided on, so the next pass decides it
    again (an info with its time back and the range); a told row the database did not take is held and stored first by
    the next pass, which decides nothing until it is (never told twice; the /code-review of HAS-503). The counts, the
    range seen and that row are in memory - after a restart the
    range covers the passes since ("the range not known" when none). `source_alert` kind `frequency`, source `meter` (V17,
    beside a silent meter: the unique index is a source and a kind). Notices on the technical channel, never SMS.
  - `FrequencyState` holds the last reading (not the episode): `GET /status` answers `grid.frequency` (left out while not
    known) and `grid.frequencyOff` (`null` while not known); `AutomationWatch` holds the start of a charge before a planned
    outage while it is off (logged once an outage) - the inverter would not connect - and starts once it is back.
  - Proven by a real event only (owner rule): the next generator of Tauron; the words are approved on that message.
- **The grid balanced hour by hour** (HAS-612, package `days`) - what is easy to break:
  - **Why**: the invoice of November 2026 settled 1017 kWh imported and 12 exported, while the 3EM counted 1017.6 / 19.8
    and the eLicznik hours summed 910.8 / 19.5 (27 days) - about 7.5 kWh of the export was netted away within its hours and never credited.
    Tauron balances the energy taken and given within every hour ("bilansowanie miedzyfazowe"): only the net of an hour
    counts. Netting the hours gave 1010.0 / 12.2 of the 3EM and 903.5 / 12.2 of the eLicznik - the export of the invoice.
    The import of the 3EM after netting is about 7 kWh below the invoice (its excise names 1024 kWh taken before the
    netting: the meter of Tauron counts about 0.6 % more than the 3EM) - so the estimate of "bought" is that much low.
  - `GridHoursRepository` (one statement, PostgreSQL only - `DISTINCT ON`): the last `grid_reading` with both counters
    before the span and the last of each hour of it; `HourlyBalance` (pure, `HourlyBalanceTest`) nets the consecutive
    points, rounded to 2 decimals at the end; an hour without a reading is netted together with the next known one, so the
    total stays the counter difference. Not known without the point before or without an hour in the span.
  - `DayCloser` stores `energy_day.settled_imported` / `settled_exported` (V29) beside the raw counters; **V29 settled
    every day closed before it the same way in SQL** (owner, 2026-12-10; `EnergyDaySettledMigrationTest`) - the first day
    of the table (no reading before it) stays NULL. The settlement (`DaysService`) counts a day by its settled pair,
    a day without one by its raw counters; `imported` / `exported` of `/days`, `/months` and the summary stay raw.
  - `/days` and `/months` answer `settledImported` / `settledExported` (a month left out while none of its days has the
    pair); credited = settledExported x ratio. **The eLicznik figures of `/months` are netted in SQL**
    (`ElicznikRepository.DAYS`, the two 02:00 hours of the night the clocks go back netted apart, as the portal answers
    them); those of `/days` stay raw.
  - The daily summary settles today by `GridHours` from midnight (the stored readings, up to a minute behind `/flows`),
    by the counters of `/flows` while its hours are not known.
  - A rollback below 0.34.0 is safe: the older version ignores the two columns (rehearsed).
  - **Rehearsed** (2026-12-10): the released 0.33.0 image applied V1-V28 on a throwaway PostgreSQL with SSL, readings of a
    day inserted, the new jar V29: the day closed settled 2.7 / 2.8 kWh as computed by hand, `/days` and `/months`
    answering the pair beside a month closed before; 0.33.0 started again on the migrated database. The backfill as a
    SELECT on production (2026-12-10): November 1010.03 / 12.23 of 30 days, December 379.60 / 18.80, October 4 of 5 days.
  - Proven by a real event (DoD): the invoice of December 2026 (January 2027) against `settledImported` / `settledExported` of the month.
- **The eLicznik portal of Tauron** (HAS-340, package `elicznik`) - what is easy to break, and what to do when it breaks:
  - **There is no official API.** The requests are those of the Python `elicznik` scraper (mlesniew) and the Tauron AMIplus
    integration of Home Assistant (PiotrMachowski), both fixed for the move of the login of Tauron to Keycloak in June
    2026, and checked in the owner's browser on 2026-11-10: `GET logowanie.tauron-dystrybucja.pl/login?service=<portal>`
    redirects to the CAS endpoint of the realm `ext` (`/realms/ext/protocol/cas/login`) whose page has
    `form#kc-form-login` (`username`, `password`, `credentialId`; no CAPTCHA); its POST redirects back to the portal
    with a ticket and the session cookie `PHPSESSID`; `POST /ustaw_punkt site[client]=<meter>` sets the point of the meter;
    `POST /energia/api` (`from`, `to` as `dd.MM.yyyy`, `profile=full time`, `type=consum|oze`, `energy=1|2`) the hours,
    `POST /odczyty/api` (`type=energia-pobrana|energia-oddana`) the registers. `ElicznikClient` follows the redirects
    itself (`followRedirect(false)`) with a `CookieJar` of the pass - a WebClient keeps no cookies.
  - **Read `allData`, never `values`** (`ElicznikAnswers`, pinned on the answers of 2026-11-10 in
    `src/test/resources/elicznik/`, rebuilt without the meter id): `Hour` 1-24 is the hour ending at it; the night the
    clocks go back has 25 rows, the first 02:00 - 03:00 with `Extra: "T"` (`values` sums the two into one); the night
    they go forward 23 rows without hour 3 (`values` has a null there). `Date` is the same for every row - not read.
    An hour not known yet has `EC`, `Status` and `Extra` null - never 0. The registers are whole kWh (`C`), one a day up
    to yesterday, dated `dd.MM.yyyy 23:59:59`.
  - **A day is stored only whole** (`ElicznikDay`): both lists answer every hour of the day on the clock of the house (23 /
    24 / 25), each once and known; `elicznik_hour` (V15, key day + hour + repeated, `repeated` only for hour 3) is inserted
    with `ON CONFLICT DO NOTHING` - a pass cut short leaves a day partly stored, which counts as missing and is completed
    the next morning. Kept forever, never changed.
  - **One login a day at most** (`ElicznikFetch`, cron `energy.elicznik.fetch-cron` **10:00**, bounded at 5 min - 06:00 until HAS-422: on 2026-11-12 the portal had served
    hours 1-5 of the day before at 06:00 and all of it by 09:48): the days of the
    last `retry-days` (7) not stored whole and the registers not stored decide; nothing missing - no login at all. A day not
    served whole is asked again the next morning; the morning it drops out of the window it is a WARN ("given up"). By hand
    `POST /elicznik/fetch`, refused while one runs or within `fetch-every` (PT1H) of the last login (`FETCH_TOO_SOON`) - the
    portal blocks an account after too many logins. Previous day at 22:10 was already whole (2026-11-10); a day is
    compared with the 3EM (`energy_day`) when it is stored - more than `warn-above` (5 %) apart is a WARN, never an alert.
  - **The failures** are named by step (`ElicznikException`): the form not found or the login not leading back to the
    portal (the login of Tauron changed), the form answered again (the password expired or the account changed), `/blokada`
    or "Przekroczono maksymalną liczbę logowań" (blocked - too many logins), an answer without `success` or not JSON
    (the session expired or the API changed) - **except a register not read yet**, answered `{"success":false,"data":[]}`
    (HAS-422): no register yet, asked again the next morning, never a failed morning. Each a WARN; failed mornings for `alert-after` (3 days) one alert on
    Discord, the next good fetch an info; the run in memory - a restart counts anew.
  - **When it breaks** - what to check: the log line of the morning names the step. (1) Log in by hand in a browser at
    https://elicznik.tauron-dystrybucja.pl - a password that expired is changed there and put into the secret `energy`
    (`elicznik-password`), then the pod restarted. (2) A blocked account: wait (the portal lifts it), never retry in a loop.
    (3) "form not found" / "did not lead back": read the current sources of the two projects above and compare the flow;
    the samples of the tests are answers of the real portal - record new ones the same way (read only, the owner logged
    in) when the answer changes. (4) A day missing for longer than `retry-days` is not fetched again by itself - raise
    `retry-days` for a morning.
  - **Never in a log** (`LogbookConfig`): the form fields `username` and `password`, the headers `Cookie`, `Set-Cookie` and
    `Location` (the ticket), the codes of the login in the query, and **every HTML page naming the portal** (it shows the
    owner and the address of the house) - replaced by its length. The JSON of the readings stays. `ElicznikProperties`
    prints no account. The point of the meter is the manifest's (`elicznik-meter-id`), the account the secret's.
  - YAML reads `1_2_3` as the number 123 (underscores are digit separators) - a meter id written in a YAML file is quoted.
- **The map of type 33** (`Type33`, pinned by `Type33Test` on `src/test/resources/solax/*.json` - answers of
  2026-10-23 19:52, 2026-10-27 20:49, 2026-10-28 10:27 and 2026-10-29 19:09 with invented dongle and inverter serials;
  the last three compared with SolaxCloud (the last one with the Pro 3EM as well), Developer Platform `v2/device/realtime_data` and `v2/plant/realtime_data`, within one
  refresh - by night and by day).
  Words of `Data`, unsigned unless marked; totals are two words, the low one first:

  | Index | Value | Served |
  |---|---|---|
  | 0-2 | AC voltage per phase ÷10 V | `phases.*.voltage` |
  | 3-5 | AC current per phase ÷10 A | `phases.*.current` |
  | 6 | frequency ÷100 Hz | `frequency` |
  | 7 | power factor ÷100 | `powerFactor` |
  | 8-10 | AC power per phase W, signed | `phases.*.activePower` |
  | 11 | AC power W, signed | `acPower` |
  | 12 / 13 | PV1 / PV2 voltage ÷10 V (cloud `MPPT1Voltage`, `MPPT2Voltage`) | `pv.pv1.voltage`, `pv.pv2.voltage` |
  | 14 / 15 | PV1 / PV2 current ÷10 A | `pv.*.current` |
  | 16 / 17 | PV1 / PV2 power W (cloud `MPPT1Power`, `MPPT2Power`; their sum `MPPTTotalInputPower`) | `pv.*.power`, `pvPower` |
  | 18 | run mode (0 waiting, 1 checking, 2 normal, 3 fault, 4 permanent fault, 5 updating, 6 EPS check, 7 EPS, 8 self test, 9 idle, 10 standby) | `runMode` in words |
  | 32-33 | grid power of the inverter's meter W, **32-bit signed, low word first, negative while the house takes** (cloud `gridPower`) - followed the Pro 3EM within 5-100 W over six samples of an import of 1.5-1.8 kW; about 0 by day while the battery balances the house | `gridPower`, the sign turned: positive = taken, as `/grid` |
  | 36 | battery voltage ÷10 V | `battery.voltage` |
  | 37 | battery current ÷10 A, signed | `battery.current` |
  | 38 | battery power W, signed (negative = discharging) | `battery.power` |
  | 42 | inverter temperature °C | `temperature` |
  | 89 | battery SOH % | `battery.health` |
  | 91-92 | total AC output ÷10 kWh (cloud `totalACOutput`) | no |
  | 93 | AC output today ÷10 kWh (cloud `dailyACOutput`, the plant `dailyYield`) | no |
  | 94 / 96 | AC input total / today ÷10 kWh | no |
  | 97-98 / 99-100 | battery discharged / charged total ÷10 kWh | no |
  | 101 / 102 | battery discharged / charged today ÷10 kWh | `dischargedToday`, `chargedToday` |
  | 103-104 | total yield ÷10 kWh | `totalYield` |
  | 105 | yield today ÷10 kWh (cloud `dailyYield` of the inverter) | `dailyYield` |
  | 109-110 / 111-112 | exported / imported total ÷10 kWh (the inverter's own meter) | no |
  | 113 / 115 | exported / imported today ÷10 kWh | no |
  | 122-124 | the battery voltage, current, power again, from the BMS | no |
  | 125 | SOC % | `battery.soc` |
  | 127 | battery temperature °C, signed | `battery.temperature` |
  | 138 | battery cycles | `battery.cycles` |
  | 167-169 | voltage per phase at the grid connection point ÷10 V - 0 with the grid lost | `gridPoint` (not served; the outage watch, HAS-334) |

  Information[2] is the inverter serial (checked against the registry). The grid power of the SOLAX is served with the
  inverter only, not stored - the grid history is the Pro 3EM's (`grid_reading`, HAS-327). **Still unknown**: the EPS
  voltages and powers (0 while the grid is there). Not identified though non-zero: 40, 43-46, 48-49,
  88, 90, 106, 121, 126, 128, 130-137, 139-145, 162-166, 170-179, 186-191.
- **Tests use `mockwebserver3`** (the clients of the dongle and of database-service), never the legacy
  `mockwebserver` (JUnit 4).
- **Surefire activates the `test` profile for every class**; the `includes` match only
  `**/*Test.java` and `**/*IT.java`.
