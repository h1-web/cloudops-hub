# CloudOps Hub Playwright E2E

Browser end-to-end tests for the key A01–A10 flows, run by the GitHub Actions `e2e` job
(see `.github/workflows/ci.yml`). The Windows Edge CDP smoke scripts in `tools/acceptance` are
kept as historical evidence and a local acceptance path; these tests are the cross-platform
CI counterpart.

## What the `e2e` job does

1. Starts MySQL 8.0.42 on the runner's host network (so `current_user()` is `user@127.0.0.1`,
   which `tools/acceptance/SeedSmokeFixtures.java` verifies) and creates a fresh database
   `cloudops_e2e_<12 hex>` with two least-privilege users (`run`: SELECT/INSERT/UPDATE;
   `flyway`: + CREATE/ALTER/INDEX/REFERENCES).
2. Builds the JAR (`./mvnw -DskipTests package`) and the frontend (`pnpm install --frozen-lockfile && pnpm run build`).
3. Runs `SeedSmokeFixtures seed` (compiled against the JAR's `BOOT-INF/classes` and `BOOT-INF/lib/*`)
   to apply Flyway V1–V14 and create the run fixtures + `fixture.json`.
4. Runs `SeedSmokeFixtures serve` on port `18080` (with `--cloudops.sync.execution.enabled=true`)
   and `tools/acceptance/acceptance-gateway.mjs` on `18081` to serve `frontend/dist` and proxy
   `/api/v1` to the backend.
5. Runs `npx playwright test` with `E2E_BASE_URL=http://127.0.0.1:18081`,
   `E2E_FIXTURE_FILE=<rundir>/fixture.json` and `CLOUDOPS_SMOKE_LOGIN_A/B`.

## Running locally

Requires Node.js 22.12+, JDK 17, and a MySQL 8 instance reachable at `127.0.0.1:3306`.

1. Create an empty database `cloudops_e2e_<hex>` and the two users as in the job steps.
2. Export the same `CLOUDOPS_SMOKE_*` variables (see `docs/ACCEPTANCE.md`) with
   `CLOUDOPS_SMOKE_DB_URL=jdbc:mysql://127.0.0.1:3306/cloudops_e2e_<hex>`.
3. Build the JAR + `frontend/dist`, compile/run `SeedSmokeFixtures seed`, start `serve` and the gateway.
4. In `e2e/`: `npm install --no-save` then `npx playwright install chromium`, then
   `E2E_BASE_URL=http://127.0.0.1:18081 E2E_FIXTURE_FILE=... CLOUDOPS_SMOKE_LOGIN_A=... CLOUDOPS_SMOKE_LOGIN_B=... npx playwright test`.

## Notes

- The spec reads the `fixture.json` written by `SeedSmokeFixtures` (tenant IDs, user names) and the
  two login passwords from the environment; it never hard-codes identities.
- Test order mirrors `tools/acceptance/browser-smoke.mjs` because tests share server state
  (e.g. A05 registers `mock-acct-a` before A07 asserts 20+1 resource pagination).
- `SeedSmokeFixtures` was updated in S9 to accept the `cloudops_e2e_` schema prefix and to verify
  Flyway versions 1–14 (it previously only listed 1–9).
