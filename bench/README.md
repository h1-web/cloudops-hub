# CloudOps Hub k6 benchmark

Read-path load benchmark for a logged-in tenant admin, run manually via the
`.github/workflows/bench.yml` workflow (`workflow_dispatch`) or locally against a running
backend.

## Scenarios

`k6.js` signs in once per VU (Argon2id is intentionally slow, so it is excluded from the
steady-state latency), then loops with a think time:

| Request | Custom metric |
| --- | --- |
| `GET /api/v1/auth/csrf` + `POST /api/v1/auth/login` (once per VU) | `cloudops_auth_duration` |
| `GET /api/v1/tenants/{tenantId}/members/me` | `cloudops_role_duration` |
| `GET /api/v1/tenants/{tenantId}/resources?limit=20` | `cloudops_resources_duration` |
| `GET /api/v1/tenants/{tenantId}/sync-jobs?limit=20` | `cloudops_sync_jobs_duration` |
| `GET /api/v1/tenants/{tenantId}/audit-logs?limit=20` | `cloudops_audit_duration` |

Thresholds (reference values for a CI runner; adjust from the first real run): `http_req_failed`
< 1%, checks > 99%, auth p95 < 2000 ms, read endpoints p95 < 500 ms.

## Environment variables

| Variable | Meaning | Default |
| --- | --- | --- |
| `BASE_URL` | Backend or same-origin gateway root | `http://127.0.0.1:18080` |
| `USERNAME`, `PASSWORD`, `TENANT_ID` | Fixture user and tenant (from `fixture.json`) | required |
| `VUS` | Virtual users | `5` |
| `DURATION` | k6 duration | `30s` |
| `THINK_SECONDS` | Sleep between iterations | `0.5` |

## Local run

1. Start the backend with fixtures (same setup as `e2e/README.md`: `SeedSmokeFixtures seed` + `serve`).
2. Run with k6 (binary or Docker):

```bash
docker run --rm --network host -v "$PWD/bench:/bench" -w /bench \
  -e BASE_URL=http://127.0.0.1:18080 -e USERNAME=<fixture user> -e PASSWORD=<login A> \
  -e TENANT_ID=<fixture alpha> grafana/k6 run k6.js
```

`handleSummary` writes `bench/k6-summary.json` (metrics + threshold results).

## Notes

- The bench workflow reuses `tools/acceptance/SeedSmokeFixtures.java` (which accepts the
  `cloudops_bench_` schema prefix since S10).
- Not covered: write paths (register/sync/retry), concurrent background sync, database slow
  query analysis.
