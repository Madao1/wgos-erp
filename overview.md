# WGOS ERP — Codebase Overview

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.4.4 |
| ORM | MyBatis Plus 3.5.9 |
| Database | PostgreSQL 16 |
| Authentication | Sa-Token 1.40 (JWT) |
| Authorization | Casbin 1.80 |
| Build | Maven (multi-module) |
| Deployment | Docker Compose |

---

## Module Structure

| Module | Purpose | Status |
|---|---|---|
| `common` | BaseEntity, ApiResult, BusinessException | Done |
| `iam` | Identity & Access Management | Skeleton (domain models only) |
| `hr` | Human Resources & Admin | Stub only |
| `party` | Unified party (customers/suppliers) | Stub only |
| `bidding` | Tendering & Bidding | Stub only |
| `project` | Project Management | Stub only |
| `supply-chain` | Supply Chain | Stub only |
| `finance` | Financial Management | Stub only |
| `archive` | Document Archive | Stub only |
| `workflow` | Workflow Engine | Stub only |
| `report` | Reporting & Analytics | Stub only |

---

## DDD Layer Pattern

Every module follows the same 4-layer structure:

```
{module}/src/main/java/com/wgos/erp/{module}/
├── interfaces/      — Controllers, DTOs, request/response mapping
├── application/     — Use case orchestration (ApplicationService)
├── domain/
│   ├── model/       — Aggregate roots, entities, value objects
│   ├── repository/  — Repository interfaces (domain-defined)
│   └── event/       — Domain events for cross-aggregate communication
└── infrastructure/  — MyBatis Plus mapper implementations
```

---

## Top-Level Directory Structure

```
wgos-erp/
├── pom.xml                          — Parent POM, all module + dependency declarations
├── CLAUDE.md                        — Project constitution and AI red lines
├── AGENTS.md                        — 8 development red lines
├── overview.md                      — This file
├── 目录说明.md                        — Directory explanation (Chinese)
│
├── src/main/
│   ├── java/com/wgos/erp/
│   │   └── WgosErpApplication.java  — Spring Boot entry point (port 8080, /api/v1)
│   └── resources/
│       └── application.yml          — Centralized config (DB, MyBatis, Sa-Token)
│
├── common/                          — Shared base classes
├── iam/                             — Identity & Access Management (Phase 1 active)
├── party/                           — Unified party management
├── hr/                              — Human Resources
├── bidding/                         — Bidding & Tendering
├── project/                         — Project Management
├── supply-chain/                    — Supply Chain
├── finance/                         — Financial Management
├── archive/                         — Document Archive
├── workflow/                        — Workflow Engine
├── report/                          — Reporting & Analytics
│
├── db/init/
│   └── 01-iam.sql                   — IAM schema (6 tables)
│
├── deploy/
│   └── docker-compose.yml           — PostgreSQL + Spring Boot containers
│
└── docs/
    ├── 01-模块开发说明-IAM.md
    └── docs/
        ├── AI_DEVELOPMENT_CONSTITUTION.md
        ├── DEVELOPMENT_STANDARD.md
        └── AI_TASK_TEMPLATE.md
```

---

## Database Schema (IAM — Phase 1)

| Table | Key Columns | Purpose |
|---|---|---|
| `sys_account` | id, username (UNIQUE), password_hash, real_name, mobile, email | User accounts |
| `sys_role` | id, name (UNIQUE), role_type, description | System roles |
| `sys_permission` | id, code (UNIQUE), name, module | Permission points |
| `sys_role_permission` | role_id (FK), permission_id (FK) | Role-permission join |
| `sys_position` | id, name, org_code | Job positions |
| `sys_assignment` | id, account_id (FK), position_id (FK), is_primary | User-position assignment |

---

## API Conventions

- **Base path**: `/api/v1`
- **Pattern**: `/api/v1/{module}/{resource}/{id}`
- **Auth header**: `Authorization: {jwt-token}`
- **Response envelope**:
  ```json
  { "ok": true, "data": {}, "message": "string" }
  ```

---

## Current State

**~186 lines of Java across 9 files.**

- `common` — fully implemented
- `iam` — domain models + repository interface only; no controller, application service, or mapper yet; no working endpoints
- All other 9 modules — directory stubs with zero Java files
- No test suite exists

---

## Business Domain — Main Chain

```
经营获取 → 中标 → 项目主档 → 需求 → 采供方案 → 供应链执行 → 成本入账 → 财务事实 → 档案归集 → 指标预警
```

Business development → Win bid → Project master record → Requirements → Procurement plan → Supply chain execution → Cost accounting → Financial facts → Archive → KPI alerts

---

## Development Phases

| Phase | Modules | Focus |
|---|---|---|
| 1 (current) | common + iam | Auth, permissions CRUD |
| 2 | hr + party + bidding | HR, master data, tendering |
| 3 | project + supply-chain + finance | Core operational chain |
| 4 | archive + workflow + report | Archive, workflow, analytics |

---

## Key Architectural Constraints

1. **No bottom account boundary breach** — each master data domain (inventory, finance, project cost, archive) has exactly one authoritative source; no duplication across modules.
2. **7 base data tables are locked** — AI must not modify field definitions on the 7 foundation tables (公共底座, 人事行政, 招投标, 项目管理, 物资供应链, 服务供应链, 经营财务).
3. **All metrics must be traceable** — every KPI traces to an authoritative source in the 7 base tables; no Excel patchwork.
4. **Don't delete unfamiliar code** — ask before deleting any function, table, or route.
5. **No opportunistic optimization** — don't refactor or reformat code outside the current task scope.
6. **No casual dependencies** — justify necessity; MIT/Apache licenses only.
7. **Never modify `.env` / DB connection config** — connection pool, timeout, and passwords are untouched.
8. **No breaking API changes** — mark old interfaces `@Deprecated`; retain for at least 2 release cycles.

**DDD rules:**
- Aggregates reference other aggregates by ID only — no direct object references across boundaries.
- One transaction modifies one aggregate only.
- Cross-aggregate changes use domain events (eventual consistency).
