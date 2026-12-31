# Demo world export, format `rp-demo-export/2`

Written by `python3 export_world.py export DIR [--pack NAME]` (no network). Changes from /1:
attributes carry `system` (the hero launches' `retentionPolicy`); `${case:KEY}` placeholders
where the data shows a library case id; `--pack` writes a self-contained single-pack export with
its own manifest; `export_world.py compare` defines what a generator's output must match. Purpose: the input of a Java
generator in service-api ("Generate demo data"), which only has to load files, substitute T0 and
write; no Python model, no randomness, no hashing at runtime.

## Rules

- **Time.** Every time is relative to T0, the generation moment: `*OffsetMs` fields are
  milliseconds from T0 (negative = before T0); milestones use `startDayOffset`/`endDayOffset`,
  days from *day zero* = 00:00 UTC of the day on which night N15 starts (`calendar.json`).
  Nothing holds an absolute date. The checks export at T0 = 1 800 000 000 s; the offsets do not
  depend on it.
  The service-api generator does not take T0 = the generation moment as is: it moves T0 so that
  the latest event of a pack (the end of its newest launch, or a later start of a TMS run on a
  night) is the generation moment, and logs the T0 it used (give it as `--t0` to `compare`).
  Runs pinned to a day always start at day zero of that T0 plus their days and hours, and no
  event of a pack may be after the generation moment; this rule wins: when a pinned run would
  start after it, T0 moves back to the last second of the previous day zero, and the newest
  launch then ends before the generation moment.
- **References.** No server id appears. Objects are referred to by symbolic refs:
  `launch:<pack>/<stream>/<label>`, items `i0..in` inside their launch file (`parent`, `retryOf`),
  `case:<key>`, `folder:<name>`, `milestone:<name>`, `plan:<name>`, `run:<name>`,
  tickets by key (`tickets.json`), filters by name (widgets refer to filters by name).
- **Attributes** are `{key, value, system}`. System attributes (`retentionPolicy: regular` on
  the hero launches) are written like the others; the API stores them but does not return them
  on launches, so a live comparison cannot see them.
- **Case placeholders.** Where the data shows the id of a library case, the export holds
  `${case:<test key>}`: item attribute `tms_id`, release gate lines and PR checklists in launch
  descriptions, the first line of test descriptions, the skip note of blocked tests. Write the
  TMS library first and replace each placeholder with the display id the server gave the case
  with externalId `demo:<test key>` (TC57); without a library, with the key itself.
- **Defect types.** `issue.type` is a built-in locator (`pb001`, `ab001`, `si001`, `nd001`,
  `ti001`, `NOT_ISSUE`) or `subtype:<long name>` = a sub-type of the pack's `settings.json`,
  created before the launches. `issue: null` on a failed item = left To Investigate.
- **Markers** (`org.json` `markers`): launch uuid prefix `de30da7a-` (the generator derives the
  rest from project, launch name and build), case externalId `demo:`, folder and plan
  description prefixes, `managed-by: rp_dashboards` on filters and
  dashboards. "Remove demo data" deletes by these markers.
- **Attachments** are files under `attachments/<sha256-16>-<name>`, referenced from the log
  entry (`logs[].attachment`) or the TMS result (`screenshot`). Shared files are stored once.
- **Determinism.** Two exports are byte-identical (`export_world.py check`); `manifest.json`
  lists every file with its sha256 and the counts.

## Layout

| Path | Content |
|---|---|
| `manifest.json` | format, `packs` (all three, or the one of `--pack`), counts per pack, total bytes, file -> sha256 |
| `org.json` | teams, projects (slug, name, pack, `createdByGenerator`: true for every project; the generator creates all of them, the hero's Demo Quality Hub included), markers. The generator creates no user |
| `calendar.json` | night rule (`N(k) = T0 - anchorBackSeconds - (15-k) days`), all milestones with day offsets |
| `tickets.json` | the ticket registry: key, title, url, `btsUrl`, `btsProject` (the key prefix: BUG, AUTO, INFRA; the same values on every link the kit writes, items and TMS executions alike), tests, opened, fixed, PRs |
| `packs/<pack>/settings.json` | project attributes, defect sub-types, pattern rules |
| `packs/<pack>/dashboards.json` | filters (conditions, orders, description) and dashboards (widgets with type, filters by name, fields, options, layout), blueprints already expanded |
| `packs/<pack>/launches/NNN-<stream>-<label>.json` | one launch: name, mode, description, attributes, start/end offsets, `items` in creation order: ref, parent, type, name, description, attributes, hasStats (false = nested step), retry, retryOf, codeRef, testCaseId, status, start/end offsets, issue, logs (level, offsetMs, message, attachment) |
| `packs/<pack>/tms.json` | attribute dictionary, folders, cases (externalId, folder, priority, attributes, preconditions, estimate, steps), milestones, plans (milestone, attributes, cases), runs (plan, kind manual or sync, build, `description` (the text the seeder writes on the run), start: `startOffsetMs` from T0 for runs on a night, or `startDayOffset` + `startHoursUtc` for runs pinned to a calendar day such as the 5.13.0 sign-off; attributes, cases, results with status, comment, ticket, screenshot) |
| `attachments/` | the files |
| `FORMAT.md` | this document |

Packs: `hero` -> project `demo-quality-hub` ("Demo Quality Hub"), `start` ->
`demo-getting-started` ("Demo Getting Started", what the per-project button should give), `team` ->
`demo-auto-analyzer` ("Demo Auto-Analyzer"). Only the project name and slug carry "Demo ": inside
these projects every object keeps the name of its pack.

A single-pack export (`--pack start`) holds only that pack's project, its milestones, the tickets
and the files it references: the start pack is 17 files, about 0.4 MB.

## Plan coverage

How the product counts it (`TmsTestPlanStatisticsRepository.getExecutionStatisticsByTestPlanIds`)
and the kit models it (`tms_model.plan_stats`): `total` = cases in the plan; `covered` = plan cases
whose latest execution in at least one run (manual launch) of the plan is PASSED or FAILED.
SKIPPED and TO_RUN do not count, and a case that was executed in a run but is not a plan member
does not count either. Each run holds one execution per case, so "latest in a run" is that
execution. Start pack: 25 cases, 24 covered (the manual case G1 is SKIPPED, "BLOCKED: invitation
mail not delivered"). Hero release 5.14.0: 214 / 217.

## Server limits (checked by `export_world.py validate`, `check` and `plan --check`)

The Java generator writes past the request validation, where builders trim or cut text without
an error; the export never relies on that. Every value must already satisfy:

| Object | Limit |
|---|---|
| Launch name | no leading/trailing whitespace, 1..256 |
| Launch description | no leading/trailing whitespace, at most 2048 |
| Item name | no leading/trailing whitespace, 1..1024 |
| Item description | no leading/trailing whitespace, at most 2048 |
| Test case id | at most 1024 |
| Attribute key and value (launch, item) | at most 512 each; value required |
| Issue comment | no leading/trailing whitespace, at most 65536 |
| Ticket | key at most 64, url at most 256 and http(s), btsUrl and btsProject present |
| Defect sub-type | long name 3..55, short name 1..4, hex color, group not NOT_ISSUE, long names unique |
| Pattern rule | type STRING or REGEX, value required, names unique (case-insensitive) |
| Filter | name 3..128, description plus the marker line at most 1500, 1..20 conditions, at least one order |
| Dashboard | name 3..128, description plus the marker line at most 1500, names unique |
| Widget | name 3..128, unique on its dashboard, description at most 1500, known type, fields resolve against the pack's sub-types |

`${case:KEY}` placeholders are measured as written (the display id that replaces them is shorter).

## Writing order (what the import in `export_world.py import` does, and the Java side must do)

1. Project (if created by the generator).
2. `settings.json`: project attributes, sub-types (remember their locators), pattern rules.
   Turn auto-analysis off (`analyzer.isAutoAnalyzerEnabled=false`) before any launch, or do
   not publish the launch-finished event: decisions are written once and never overwritten.
3. `tms.json` library (attributes, folders, cases): collect display ids for `${case:KEY}`.
4. Per launch: start the launch at `T0+startOffsetMs` with the marker uuid; start items in
   file order (parents first, nested steps under their test); write the logs of each item with
   their files; finish items in reverse order with their status (skipped = `NOT_ISSUE`); finish
   the launch; once analyses have ended (or with auto-analysis off), set the defect decisions
   (`issue`: type, comment, ticket links).
5. `dashboards.json`: filters, then dashboards and widgets.
6. `tms.json`: milestones (automatic status off), plans with members, runs bound to their plan,
   results.

## Checking a generator: `export_world.py compare A B --pack P`

A and B are export directories or `live:<project key>` (give `--t0` of the live side and
`--tms-map <state file>` to resolve the placeholders to the project's display ids). Both are
reduced to one snapshot; launches are matched by (name, `build` attribute), items by the path of
names in the tree (siblings with the same name numbered in start order).

Must match: the set of launches; per launch mode, description, non-system attributes, start/end
offsets from T0 to the ms, executions and defects per type; per item type, status (test steps;
suite status is computed by the server), hasStats, codeRef, testCaseId, non-system attributes,
start/end offsets, defect type (built-in group or `subtype:<long name>`), comment, tickets
with their btsProject,
retries (status and start); per item every log (level, offset, sha256 of the message, sha256 of
the attachment); no decision with `autoAnalyzed=true`; defect sub-types, pattern rules, filter
names, dashboards with widget names and types. Between two exports also system attributes.

May differ: ids, uuids, launch numbers, owners, absolute times, system attributes on a live side,
attachment ids/thumbnails/creation dates, unique-error clusters, pattern-rule tags, the analyzer
index, suite statuses, TMS (checked by `seed_tms.py verify`) and projects.

Checked 2026-12-23: the /2 export against the stand's quality-hub (73 launches, 7,579 listed
items, 19,514 logs, attachments downloaded), getting-started and auto-analyzer: identical. The
stand's quality-hub shows 84 launches: the 73 of the export plus the 11 TMS runs, which are
launches too and are in `tms.json` (the earlier 76 = 73 + the 3 runs of the older kit).

## Consumer

Consumed by service-api demodata/world (EPMRPP-124813).
