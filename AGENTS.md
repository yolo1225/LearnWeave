# AGENTS.md

## Project direction

LearnWeave is an AI-assisted learning platform supporting different domain goals and selected materials. Personalized learning resource generation and management is a core business capability. Prioritize a usable learning loop:

```text
goal or materials -> confirmed route (diagnosis when needed) -> generate or reuse resources
-> study and practice -> feedback and targeted resources -> independent verification
-> route and resource update
```

The first refactoring example is MySQL basics and SQL practice (`mysql_basics`), selected by the user. It is not yet implemented; `ai_app_dev` remains the existing runtime fixture and historical evaluation domain. Do not rename old data or rewrite results. Full profiling and diagnosis are not universal prerequisites for reading. Source collections, learning routes and private progress are separate objects; reading ahead does not prove mastery. The competition has ended. Build a maintainable, deployable product that demonstrates real engineering ability through implementation and reproducible evidence. Competition quotas and historical architecture choices are not product requirements.

## Read before changing product or architecture

1. `docs/README.md`: document status and authority.
2. `docs/requirements.md`: product goals and acceptance evidence.
3. `docs/modules.md`: boundaries and existing code mapping.
4. `docs/design.md`: current stack versus proposed Java/Python architecture.
5. `docs/project-conventions.md`: engineering rules.

Current user instructions take precedence. Requirements own product goals and acceptance, modules own responsibility boundaries, design owns architecture, and `docs/development-roadmap.md` is the single project-wide source for implementation sequence and phase gates. Do not create parallel plans. Delete superseded planning documents and repair their references; retain raw measurement evidence and active runtime contracts.

## Current stack and migration direction

- Running: Vue 3/TypeScript, FastAPI/Python 3.12, LangGraph, MySQL 8, ChromaDB, Redis and SSE.
- Refactoring target, not yet implemented: Java 21/Spring Boot modular business application plus Python/FastAPI AI service using LangGraph. The user authorizes overall product and technical redesign; introduce concrete runtime changes through reviewable, verified slices.
- Keep ordinary transactions outside AI graphs. Use graphs for routing, multi-step reasoning, bounded retries or checkpoint recovery.
- Migrate vertical slices with explicit API, identity, data ownership, schema migration and rollback. The module list does not require multiple business microservices.
- Preserve object ownership checks, learner isolation, source traceability and useful failure states.

## Existing runtime compatibility

`docs/runtime-current.md`, `docs/api-v1.md`, executable models and tests describe the current implementation. V10 remains the current Agent runtime contract.

This reset does not change `backend/app/agents/contracts.py`, `state.py`, `contract_adapters.py`, `backend/tests/contracts/` or `docs/contracts/v10/`.

Future features may evolve Agent boundaries, graph topology, resource types and publication policies. Before changing an existing contract, document producers/consumers, versioning, defaults, historical records/checkpoints, migration and rollback; update models, Schema, examples and tests together. Do not silently break existing tasks or mix incompatible evaluation results.

## Evidence and quality

- Separate internal review from independent quality evaluation and measured learning outcomes.
- Retain raw scores and unknowns; never raise a measured score to satisfy a release threshold.
- Distinguish self-report, practice, repeated mistakes, unseen assessments and actual artifacts.
- Do not present unreviewed content as verified or infer practical skill from quizzes alone.
- Ordinary logs exclude names, full answers, profiles, resources and secrets.
- Use Q1–Q8 in product requirements to assess engineering maturity: security, consistency, recovery, performance, AI quality/cost, deployment and real use. Do not claim targets as achieved or invent resume metrics.
- Section 10 of product requirements owns first-trial limits, quality checks, budgets and retention defaults. These are proposed design values, not measured results or authorization to purchase services. SQL assessment must use an isolated evaluator and test database, never the platform business database.

## Local work
- Run local services directly as described in `docs/deployment.md`. Production deployment is a separate delivery task.

- Avoid two frontend servers on port 5173. Current local URLs: frontend `http://localhost:5173/`, backend `http://localhost:8000/`.
- Prefer Node first on PATH. If the NVM shim fails, prepend `D:\develop\nvm\v22.22.0` for that command.
- Run appropriate checks. Verify paths and links when changing documentation. Keep application changes scoped to the task.
- Preserve unrelated edits and generated materials. Archive historical evidence with status; do not rewrite measured results.
