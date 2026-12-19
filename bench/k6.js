import http from 'k6/http'
import { check, sleep } from 'k6'
import { Rate, Trend } from 'k6/metrics'

// S10 read-path benchmark. Run via .github/workflows/bench.yml (workflow_dispatch) or
// locally against a running backend: see bench/README.md.
const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:18080'
const USERNAME = __ENV.USERNAME
const PASSWORD = __ENV.PASSWORD
const TENANT_ID = __ENV.TENANT_ID
const THINK_SECONDS = Number(__ENV.THINK_SECONDS || '0.5')

const authDuration = new Trend('cloudops_auth_duration', true)
const resourcesDuration = new Trend('cloudops_resources_duration', true)
const syncJobsDuration = new Trend('cloudops_sync_jobs_duration', true)
const auditDuration = new Trend('cloudops_audit_duration', true)
const roleDuration = new Trend('cloudops_role_duration', true)
const checkRate = new Rate('cloudops_checks')

export const options = {
  vus: Number(__ENV.VUS || '5'),
  duration: __ENV.DURATION || '30s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    cloudops_checks: ['rate>0.99'],
    cloudops_auth_duration: ['p(95)<2000'],
    cloudops_role_duration: ['p(95)<500'],
    cloudops_resources_duration: ['p(95)<500'],
    cloudops_sync_jobs_duration: ['p(95)<500'],
    cloudops_audit_duration: ['p(95)<500'],
  },
}

function jsonBody(response) {
  try {
    return response.json()
  } catch (error) {
    return null
  }
}

function signIn() {
  const csrf = http.get(`${BASE_URL}/api/v1/auth/csrf`)
  const token = jsonBody(csrf) || {}
  check(csrf.status === 200 && token.headerName && token.token, 'csrf')
  checkRate.add(!(csrf.status === 200 && token.headerName && token.token) ? 0 : 1)

  const started = Date.now()
  const login = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    { username: USERNAME, password: PASSWORD },
    { headers: { [token.headerName]: token.token } },
  )
  authDuration.add(Date.now() - started)
  check(login.status === 200, 'login')
  checkRate.add(login.status === 200 ? 1 : 0)
}

function getJson(path, trend, name) {
  const started = Date.now()
  const response = http.get(`${BASE_URL}${path}`)
  trend.add(Date.now() - started)
  const ok = response.status === 200
  check(ok, name)
  checkRate.add(ok ? 1 : 0)
  return response
}

export default function () {
  // Argon2id login is intentionally slow; authenticate once per VU instead of each iteration.
  if (__ITER === 0) {
    signIn()
  }

  getJson(`/api/v1/tenants/${TENANT_ID}/members/me`, roleDuration, 'role')
  getJson(`/api/v1/tenants/${TENANT_ID}/resources?limit=20`, resourcesDuration, 'resources')
  getJson(`/api/v1/tenants/${TENANT_ID}/sync-jobs?limit=20`, syncJobsDuration, 'sync-jobs')
  getJson(`/api/v1/tenants/${TENANT_ID}/audit-logs?limit=20`, auditDuration, 'audit-logs')
  sleep(THINK_SECONDS)
}

export function handleSummary(data) {
  return {
    'k6-summary.json': JSON.stringify(data, null, 2),
    stdout: JSON.stringify({ thresholds: data.metrics.thresholds ?? {}, root: data.root_group ?? null }, null, 2),
  }
}
