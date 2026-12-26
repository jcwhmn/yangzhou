# yangzhou

[中文](./README.zh-CN.md)

Open-source project management with a **matching engine** at its core: Requirement × Capability pairing — single-person mode outputs skill gaps and feasibility analysis ("can I do this project? what should I improve?"), team mode outputs assignment suggestions ("who should do this?").

Kotlin · Spring Boot 4 · PostgreSQL · Next.js · CLI-first · AGPL-3.0

Status: the core is usable and dogfooded daily by the developer — the tickets for building this system are filed in this system itself.

## 30-second scenario

You have an idea, or you just picked up a chunk of work, and want to judge first whether it's feasible.

**Input** — one item, with the capabilities it needs attached:

| Requirement (attribute) | Minimum level |
|---|---|
| Java | ≥ 3 |
| Frontend | Ungraded (just needs to be usable) |
| K8s | Ungraded |

Plus your own capabilities: Java 4, Frontend unrated, K8s none.

**Output** — a per-requirement verdict, plus one aggregate signal:

- `✓ Surplus` Java (4 ≥ 3; overqualified, not shown off)
- `△ Present but ungraded` Frontend (you can do it, but you haven't rated yourself, so the gap is unknown — no pretending to compute it)
- `✗ Missing` K8s
- Aggregate: **red**, 1 missing · 0 total gap levels

Reading it: you can do it yourself, except the K8s part. Team mode works the same — swap your own capabilities for the whole team's, ranked by **fewest missing → smallest total gap** (no weighted scoring; each person carries a per-line reason — the engine suggests, a human decides).

![Item detail · verdict page: each requirement gets a ✓/△/✗, with gaps and total gap at the bottom](docs/manual/assets/13-item-verdict.png)

## Feature overview

|  |  |
|---|---|
| **Board** — columns are states, workflow is data (configurable transitions); drag to change state, optimistic updates<br>![Board](docs/manual/assets/03-project-home.png) | **Project Overview** — state distribution + feasibility signal aggregation (✓ all satisfied / △ has gaps / ✗ has missing) + my todos + risks + iteration progress<br>![Overview](docs/manual/assets/04-overview.png) |
| **Table view** — arbitrary column combinations, filter, sort, save as named views; overdue and feasibility visible in one column<br>![Table](docs/manual/assets/07-table.png) | **Sprint** — start/end window, burndown chart, state distribution, member load, pull in items<br>![Sprint](docs/manual/assets/10-sprint-detail.png) |
| **Requirements & verdicts** — an item attaches `(attribute, ≥level)`; per line the verdict gives ✓ surplus / △ short N levels / △ ungraded / ✗ missing, with "missing N · total gap M levels"<br>![Requirements](docs/manual/assets/12-item-requirements.png) | **My capabilities** — self-rate 1–4, or "ungraded"; changes reflect immediately in every project's feasibility<br>![Capabilities](docs/manual/assets/14-capabilities.png) |
| **Glossary** — workspace-level attribute dictionary: kind (skill/label/custom) × leveled or not; one dictionary shared by requirements and capabilities<br>![Glossary](docs/manual/assets/15-attributes.png) | **Project settings** — Release / Milestone sections toggled on demand; hiding them doesn't delete data<br>![Project settings](docs/manual/assets/22-project-settings.png) |
| **Member pool** — who can be assigned / enter candidates, with busy/idle status (has in-progress item / idle)<br>![Member pool](docs/manual/assets/21-members-pool.png) | Also: **Gantt chart** (read-only, envelope + milestones), **work logs** (timer / backfill / export), **standup**, **recycle bin**, **notifications**, **search**, **dependencies / checklists**, **comments & change log**, **attachments** |

> Screenshots are taken from the user manual (sample QA data, not a real project). The Gantt and work-log screenshots are still the old manual's empty states, pending re-shooting.

## Features

- **Matching engine**: an item attaches requirements (skill/label + optional level 1–4), a member attaches capabilities; per line verdict ✓ satisfied / ✓ surplus / △ short N levels / △ ungraded / ✗ missing; project-level red/yellow/green aggregation, rollup takes the worst
- **Assignment suggestions**: who does it? Ranked by fewest missing → smallest total gap, with per-line verdicts as reasons; **no weighted scoring** — stays explainable: the engine suggests, a human decides
- **Item homogeneous tree**: a single work unit, Item, with `parentId` nesting unlimited; type is an attribute, not an entity; the number prefix is the project (CHE-1)
- **Board / Backlog / Sprint / Milestone / Release**: columns are states, workflow is data (prefilled template, tweakable) — not code
- **Time dimension**: start/end dates, read-only Gantt, work logs (timer + manual backfill), Excel export
- **Collaboration**: standup view, item dependencies, checklists, recycle bin, notifications, dashboard
- **GitHub integration**: repo mounting, branch/PR association with items, on-demand commit-history pull (polling fallback)
- **Attachments**: S3-compatible storage (rustfs), travels with the item
- **CLI-first**: `yz` covers the whole operation surface; JSON/CSV import/export; REST API with OpenAPI + Scalar docs (`/scalar`)

## Core concepts

| Concept | One line |
|---|---|
| Workspace | the highest container that owns data and management (invisible in single-tenant) |
| Project | a work container: item number sequence + workflow + views |
| Item | the single work unit (not Task/Issue); homogeneous tree, unlimited nesting |
| ItemGroup | a named set of Items (v1 = Sprint); just a work-organization dimension, **not part of the matching input** |
| Attribute | the unified attribute glossary, `kind` subtype + `leveled` switch, Workspace-level |
| Requirement | the Item-side attribute: `(attribute, min-level?)`, defaults to presence matching |
| Capability | the Member-side attribute: `(attribute, level?)`, ungraded counts as presence only |
| Member | a person; roles never enter the matching input (roles translate into graded skill requirements) |

## Quick start

Prerequisites: **JDK 25**, **Node.js** (the pnpm version is pinned by `web/package.json`'s `packageManager`), **PostgreSQL 18** (default connection `localhost:5432`).

For local development use the **dev profile** (database `yangzhou_dev`, credentials already written in `application-dev.yml`), running on 8081 — real data untouched.

```bash
# 1) Create the database (an empty one is fine; Flyway creates the schema)
createdb yangzhou_dev

# 2) Backend → http://localhost:8081 (dev-profile database; explicit port to avoid clashing with a local 8080 instance)
cd backend
./gradlew :api:bootRun --args='--spring.profiles.active=dev --server.port=8081'   # Windows: gradlew.bat

# 3) Frontend → http://localhost:3000 (Next proxies /api to BACKEND_URL)
cd web
pnpm install
BACKEND_URL=http://localhost:8081 pnpm run dev
# If 3000 is taken by your local PM instance: BACKEND_URL=http://localhost:8081 pnpm exec next dev -p 3001

# 4) CLI (an empty database auto-bootstraps the first login; password must be at least 8 characters)
cd ..
backend/script/yz login --server http://localhost:8081 -u me -p <your-password>
backend/script/yz items list YPJ
backend/script/yz feasibility YPJ          # feasibility / skill gap
```

On Windows, run the CLI with `backend/script/yz.cmd` (auto-builds the jar when missing).

**Attachments (optional)**: uploading attachments needs S3-compatible storage; everything else works without it:

```powershell
D:\code\mianyang\flow-engine\script\dev-infra.ps1 up      # rustfs 9000/9001; status / down similar
```

### Common startup issues

| Symptom | Cause |
|---|---|
| Startup fails with `Could not resolve placeholder 'YANGZHOU_DB_USERNAME'` | You used the default (prod) profile. For local development pass `--args='--spring.profiles.active=dev --server.port=8081'` |
| Frontend shows only network errors | `BACKEND_URL` doesn't point at the backend port (default 8080, dev is 8081) |
| CLI says "this instance has no YPJ project" | You're connected to an empty or test database, not your everyday instance |
| Chinese output looks garbled | Run `chcp 65001` first, or use Git Bash |

## Deployment

Three always-on container profiles (prod 3000+8080 / dev 3001+8081 / test 8082 API-only), with postgres as an external shared instance. Operations manual: `docs/deploy/docker-compose.md`; start/stop via `D:/code/mianyang/flow-engine/script/app-infra.ps1 <build|rebuild|up|down|status> <prod|dev|test>`.

The prod (default profile) **ships without default database credentials** — you must provide `YANGZHOU_DB_USERNAME` / `YANGZHOU_DB_PASSWORD` (injected into the container via `infra/compose/prod.env`; see `prod.env.example` for a sample).

## Testing

```bash
cd backend
./gradlew build             # unit + static checks (ktlint)
./gradlew integrationTest   # integration, uses Testcontainers, needs Docker

cd web
pnpm test                   # component/hook tests + coverage gate
pnpm exec playwright test   # E2E: needs the test backend (8082) and web/e2e/.env (template .env.example)
```

E2E and `backend/script/api.http` both run only against the test environment (8082); see `docs/agent/testing.md` for details.

## Documentation

- `docs/adr/` — architecture decision records (three-layer containers / Item homogeneous tree / unified attributes / monorepo)
- `docs/spec/` — version specs, one file per version
- `docs/architecture/` — PlantUML class diagrams
- `docs/requirement/` — requirement specs (PRD / SRS)
- `docs/manual/USER-MANUAL.md` — user manual
- `docs/manual/ADMIN-MANUAL.md` — admin manual (install / accounts / operations)
- `docs/manual/CLI-MANUAL.md` — `yz` command reference

## License

[AGPL-3.0](./LICENSE). Migrated from MIT in 2026-10: MIT-published historical versions stay MIT for existing forks; later versions are published under AGPL-3.0.