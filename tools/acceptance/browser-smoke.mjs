import { readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { check, openEdge, SmokeFailure, waitFor } from './edge-session.mjs';

const scenarios = [
  ['A01', '登录及刷新恢复'],
  ['A02', '双企业切换及真实角色'],
  ['A03', '普通成员入口及服务端拒绝'],
  ['A04', '模拟云账号真实登记'],
  ['A05', '双企业正常同步'],
  ['A06', '同名实例隔离'],
  ['A07', '资源分页及组合筛选'],
  ['A08', '失败任务人工重试'],
  ['A09', '操作审计与责任主体'],
  ['A10', '退出及受保护请求'],
];
const result = Object.fromEntries(scenarios.map(([id, title]) => [id, { title, status: 'NOT_RUN' }]));
const browserPages = [];
const panels = {
  accounts: 'cloud-account-title', jobs: 'sync-jobs-title', resources: 'tenant-resource-title', audit: 'audit-logs-title',
};
const at = (panel, selector) => 'section[aria-labelledby="' + panels[panel] + '"] ' + selector;
const tenantApi = (tenant, suffix) => '/api/v1/tenants/' + tenant + '/' + suffix;
const isId = value => typeof value === 'string' && /^[1-9][0-9]*$/.test(value);
const [, , edgePath, origin, fixtureFile, output] = process.argv;
let setupError, teardownError;

async function run(id, page, action) {
  const started = performance.now();
  let currentPage = page;
  try {
    result[id].evidence = await action(active => { currentPage = active; });
    result[id].status = 'PASS';
  } catch (error) {
    result[id].status = 'FAIL';
    result[id].reason = error instanceof SmokeFailure ? error.message : 'unexpected-browser-failure';
    result[id].failureSession = currentPage?.actor ?? null;
    const name = id + '-' + (currentPage?.actor ?? 'setup') + '-failure.png';
    if (currentPage && await currentPage.failureScreenshot(join(output, name)).catch(() => false)) {
      result[id].screenshot = name;
    }
    throw new SmokeFailure('required-scenario-failed');
  } finally {
    result[id].elapsedMs = Math.round(performance.now() - started);
  }
}

// Only action-specific allowlisted fields from these in-memory responses enter the report.
async function api(page, path, method = 'GET', body = null) {
  return page.evaluate(async (url, verb, data) => {
    const signal = AbortSignal.timeout(4_000);
    const headers = {};
    if (verb !== 'GET') {
      const csrf = await fetch('/api/v1/auth/csrf', { credentials: 'same-origin', signal });
      if (!csrf.ok) return { status: 0 };
      const { headerName, token } = await csrf.json();
      headers[headerName] = token;
      headers['Content-Type'] = 'application/json';
    }
    const response = await fetch(url, {
      method: verb, body: data === null ? undefined : JSON.stringify(data), headers,
      cache: 'no-store', credentials: 'same-origin', signal,
    });
    return { status: response.status, data: await response.json() };
  }, path, method, body);
}

async function get(page, path) {
  const { status, data } = await api(page, path);
  check(status === 200, 'unexpected-get-status-' + status);
  return data;
}

const list = (page, tenant, type, search = '') => get(page, tenantApi(tenant, type + search));

function rows(page, panel) {
  return page.evaluate(selector => [...document.querySelectorAll(selector)]
    .map(row => [...row.cells].map(cell => cell.innerText.trim())), at(panel, 'tbody tr'));
}

async function signIn(page, user, password) {
  check(password, 'fixture-login-setting-missing');
  await page.fill('#username', user.username);
  await page.fill('#password', password);
  const mark = page.mark();
  await page.click('.login-submit');
  await page.responseSince(mark, 'POST', '/api/v1/auth/login', 200);
  await waitFor(() => page.evaluate(() => !!document.querySelector('#tenant')), 'workbench-not-visible');
  const me = await get(page, '/api/v1/auth/me');
  check(String(me.userId) === user.userId && me.username === user.username, 'unexpected-session-identity');
}

async function chooseTenant(page, tenant, role) {
  if (await page.evaluate(() => document.querySelector('#tenant')?.value) !== tenant) {
    const mark = page.mark();
    await page.choose('#tenant', tenant);
    await page.responseSince(mark, 'GET', tenantApi(tenant, 'members/me'), 200);
  }
  await waitFor(() => page.evaluate((id, wanted) =>
    document.querySelector('#tenant')?.value === id
    && document.querySelector('.role .role-badge')?.textContent === wanted,
  tenant, role), 'tenant-role-not-visible');
  const actual = await get(page, tenantApi(tenant, 'members/me'));
  check(actual.role === role, 'unexpected-tenant-role');
}

async function register(page, tenant, externalAccountId, displayName) {
  await page.fill('#external-account-id', externalAccountId);
  await page.fill('#cloud-account-display-name', displayName);
  const mark = page.mark();
  await page.click(at('accounts', 'button[type="submit"]'), '登记云账号');
  const response = await page.responseSince(mark, 'POST', tenantApi(tenant, 'cloud-accounts'), 201);
  await waitFor(async () => (await rows(page, 'accounts')).some(row =>
    row[0] === displayName && row[2] === externalAccountId), 'registered-account-not-visible');
  const { items } = await list(page, tenant, 'cloud-accounts');
  const matching = items.filter(account => account.externalAccountId === externalAccountId);
  const account = matching[0];
  check(matching.length === 1 && account.tenantId === tenant && account.provider === 'MOCK'
    && isId(account.cloudAccountId), 'registered-account-ownership');
  return { id: account.cloudAccountId, tenant, externalAccountId, http: response.status };
}

async function submit(page, account) {
  const mark = page.mark();
  await page.click(at('accounts', 'tbody button'), '发起同步', account.externalAccountId);
  await page.responseSince(mark, 'POST', tenantApi(account.tenant, 'cloud-accounts/' + account.id + '/sync-jobs'), 201);
  const { items } = await list(page, account.tenant, 'sync-jobs');
  const matching = items.filter(job => job.cloudAccountId === account.id && job.tenantId === account.tenant);
  check(matching.length === 1 && isId(matching[0].syncJobId), 'expected-one-task-for-account');
  return matching[0];
}

async function terminal(page, job, status, execution) {
  const actual = await waitFor(async () => {
    const { items } = await list(page, job.tenantId, 'sync-jobs');
    const latest = items.find(item => item.syncJobId === job.syncJobId);
    if (latest?.executionNumber >= execution && ['SUCCEEDED', 'FAILED'].includes(latest.status)) return latest;
    return null;
  }, 'sync-terminal-state-timeout', 40_000);
  check(actual.status === status && actual.executionNumber === execution
    && actual.requestedByUserId === job.requestedByUserId
    && actual.cloudAccountId === job.cloudAccountId && actual.tenantId === job.tenantId, 'unexpected-terminal-job');
  await page.click(at('jobs', '.resource-heading button'), '刷新任务与资源');
  await waitFor(async () => (await rows(page, 'jobs')).find(row => row[0] === actual.syncJobId
    && row[3] === String(execution) && row[2].includes(status === 'SUCCEEDED' ? '成功' : '失败')), 'terminal-job-not-rendered');
  return actual;
}

function jobEvidence(job) {
  return { taskId: job.syncJobId, tenant: job.tenantId, accountId: job.cloudAccountId,
    requester: job.requestedByUserId, execution: job.executionNumber,
    status: job.status, failureCode: job.failureCode, resourceCount: job.resourceCount };
}

function resourceEvidence(resource) {
  return { tenant: resource.tenantId, id: resource.resourceId, accountId: resource.cloudAccountId,
    externalId: resource.externalResourceId, name: resource.displayName, region: resource.region, status: resource.status };
}

function sameSet(actual, expected) {
  return actual.length === expected.length && new Set(actual).size === actual.length
    && actual.every(value => expected.includes(value));
}

function resourceQuery(response, expected) {
  for (const [key, values] of Object.entries(response.query)) {
    const value = expected[key];
    check(value === undefined ? values.length === 0 : values.length === 1 && values[0] === value,
      'resource-request-query-' + key);
  }
  return Object.fromEntries(Object.entries(response.query).flatMap(([key, values]) =>
    values.length ? [[key, values[0]]] : []));
}

function uniqueAudit(page, tenant, action, targetType, targetId, execution, expected) {
  // Only business identity participates in uniqueness. Payload checks run after cardinality.
  const matches = page.items.filter(row => row.action === action && row.targetType === targetType
    && row.targetId === targetId && (execution === undefined || row.executionNumber === execution));
  check(matches.length === 1, 'audit-cardinality-' + action);
  const [row] = matches;
  check(isId(row.auditLogId) && row.tenantId === tenant
    && Object.entries(expected).every(([key, value]) => row[key] === value), 'audit-payload-' + action);
  return row;
}

async function main() {
  const local = new URL(origin);
  check(local.protocol === 'http:' && local.hostname === '127.0.0.1' && local.port
    && local.origin === origin, 'invalid-browser-origin');
  const fixture = JSON.parse(await readFile(fixtureFile, 'utf8'));
  const { alpha, beta, users } = fixture;
  check([alpha, beta, fixture.pageAccountId, users.A.userId, users.B.userId].every(isId)
    && alpha !== beta && users.A.userId !== users.B.userId, 'invalid-fixture-identities');
  for (const tag of ['A', 'B']) {
    const page = await openEdge(edgePath, join(output, 'browser-' + tag), origin);
    page.actor = tag;
    browserPages.push(page);
  }
  const [a, b] = browserPages;
  let normalA, normalB, failAccount, syncedA, syncedB, failed, retried;

  await run('A01', a, async () => {
    await signIn(a, users.A, process.env.CLOUDOPS_SMOKE_LOGIN_A);
    const mark = a.mark();
    await a.send('Page.reload', { ignoreCache: true });
    await a.responseSince(mark, 'GET', '/api/v1/auth/me', 200);
    await waitFor(() => a.evaluate(() => !!document.querySelector('#tenant') && !document.querySelector('#password')),
      'reload-did-not-restore-workbench');
    const me = await get(a, '/api/v1/auth/me');
    check(String(me.userId) === users.A.userId, 'reload-identity-mismatch');
    return { login: 200, sessionAfterReload: 200, user: users.A.userId };
  });

  await run('A02', a, async active => {
    active(b);
    await signIn(b, users.B, process.env.CLOUDOPS_SMOKE_LOGIN_B);
    for (const page of [a, b]) {
      active(page);
      const { items } = await get(page, '/api/v1/auth/me/tenants');
      check(sameSet(items.map(item => item.tenantId), [alpha, beta]), 'tenant-list-mismatch');
    }
    active(a);
    await chooseTenant(a, alpha, 'ADMIN');
    await chooseTenant(a, beta, 'MEMBER');
    active(b);
    await chooseTenant(b, alpha, 'ADMIN');
    await chooseTenant(b, beta, 'ADMIN');
    return { alpha, beta, A: ['ADMIN', 'MEMBER'], B: ['ADMIN', 'ADMIN'] };
  });

  await run('A04', a, async active => {
    await chooseTenant(a, alpha, 'ADMIN');
    normalA = await register(a, alpha, 'mock-acct-a', '甲模拟云账号');
    failAccount = await register(a, alpha, 'mock-acct-fail', '甲失败模拟云账号');
    active(b);
    normalB = await register(b, beta, 'mock-acct-b', '乙模拟云账号');
    return { accounts: [normalA, failAccount, normalB] };
  });

  await run('A05', a, async active => {
    const taskA = await submit(a, normalA);
    active(b);
    const taskB = await submit(b, normalB);
    active(a);
    syncedA = await terminal(a, taskA, 'SUCCEEDED', 1);
    check(syncedA.resourceCount === 2 && syncedA.requestedByUserId === users.A.userId, 'alpha-sync-requester-or-count');
    active(b);
    syncedB = await terminal(b, taskB, 'SUCCEEDED', 1);
    check(syncedB.resourceCount === 2 && syncedB.requestedByUserId === users.B.userId, 'beta-sync-requester-or-count');
    return { jobs: [jobEvidence(syncedA), jobEvidence(syncedB)] };
  });

  await run('A03', a, async active => {
    await chooseTenant(a, beta, 'MEMBER');
    await waitFor(async () => (await rows(a, 'accounts')).some(row => row[2] === normalB.externalAccountId)
      && (await rows(a, 'jobs')).some(row => row[0] === syncedB.syncJobId), 'member-business-data-not-rendered');
    const hidden = await a.evaluate(() => !document.querySelector('#audit-logs-title')
      && !document.querySelector('#member-add-title') && !document.querySelector('#external-account-id')
      && ![...document.querySelectorAll('button')].some(button => ['发起同步', '重试任务'].includes(button.innerText.trim()))
      && ![...document.querySelectorAll('th')].some(header => header.innerText.trim() === '操作'));
    check(hidden, 'member-admin-controls-visible');
    active(b);
    const before = await list(b, beta, 'cloud-accounts');
    active(a);
    const denied = await api(a, tenantApi(beta, 'cloud-accounts'), 'POST', {
      provider: 'MOCK', externalAccountId: 'smoke-denied', displayName: '应拒绝的冒烟账号',
    });
    check(denied.status === 403 && denied.data.code === 'TENANT_ADMIN_REQUIRED', 'expected-business-403-with-csrf');
    active(b);
    const after = await list(b, beta, 'cloud-accounts');
    check(sameSet(before.items.map(x => x.cloudAccountId), after.items.map(x => x.cloudAccountId)),
      'denied-request-wrote-account');
    active(a);
    await chooseTenant(a, alpha, 'ADMIN');
    return { tenant: beta, adminControlsHidden: true, http: 403, code: denied.data.code };
  });

  await run('A06', a, async active => {
    const pageA = await list(a, alpha, 'resources', '?cloudAccountId=' + normalA.id);
    active(b);
    const pageB = await list(b, beta, 'resources', '?cloudAccountId=' + normalB.id);
    for (const [caller, page, tenant, account] of [[a, pageA, alpha, normalA], [b, pageB, beta, normalB]]) {
      active(caller);
      check(page.items.length === 2 && page.items.every(item => item.tenantId === tenant
        && item.cloudAccountId === account.id && isId(item.resourceId)), 'resource-ownership');
    }
    const vmA = pageA.items.find(item => item.externalResourceId === 'vm-001');
    const vmB = pageB.items.find(item => item.externalResourceId === 'vm-001');
    active(a);
    check(vmA?.displayName === '甲-网关', 'alpha-vm001-display-name');
    active(b);
    check(vmB?.displayName === '乙-应用' && vmA.resourceId !== vmB.resourceId, 'same-name-resource-isolation');
    return { vm001: [resourceEvidence(vmA), resourceEvidence(vmB)] };
  });

  await run('A07', a, async () => {
    const first = await list(a, alpha, 'resources');
    check(first.items.length === 20 && isId(first.nextCursor), 'resource-first-page');
    const second = await list(a, alpha, 'resources', '?beforeId=' + first.nextCursor);
    const all = [...first.items, ...second.items];
    check(second.items.length === 1 && second.nextCursor === null
      && new Set(all.map(item => item.resourceId)).size === 21
      && all.every(item => item.tenantId === alpha)
      && all.filter(item => item.cloudAccountId === fixture.pageAccountId).length === 19, 'resource-last-page');
    await waitFor(async () => (await rows(a, 'resources')).length === 20, 'first-page-not-rendered');
    const mark = a.mark();
    await a.click(at('resources', '.resource-pagination button'), '加载更多');
    const more = await a.responseSince(mark, 'GET', tenantApi(alpha, 'resources'), 200, first.nextCursor);
    const moreQuery = resourceQuery(more, { beforeId: first.nextCursor });
    await waitFor(async () => {
      const rendered = (await rows(a, 'resources')).map(row => row[1]);
      return sameSet(rendered, all.map(item => item.externalResourceId));
    }, 'resource-append-not-rendered');
    await a.choose('#resource-filter-account', normalA.id);
    await a.fill('#resource-filter-region', 'mock-cn-north');
    await a.choose('#resource-filter-status', 'RUNNING');
    const filter = a.mark();
    await a.click(at('resources', 'button'), '应用筛选');
    const running = await a.responseSince(filter, 'GET', tenantApi(alpha, 'resources'), 200, null);
    const baseFilter = { cloudAccountId: normalA.id, region: 'mock-cn-north' };
    const runningQuery = resourceQuery(running, { ...baseFilter, status: 'RUNNING' });
    await waitFor(async () => {
      const rendered = await rows(a, 'resources');
      return rendered.length === 1 && rendered[0][1] === 'vm-001'
        && rendered[0][3] === 'mock-cn-north' && rendered[0][4] === 'RUNNING';
    }, 'combined-resource-filter-not-rendered');
    await a.choose('#resource-filter-status', 'STOPPED');
    const emptyMark = a.mark();
    await a.click(at('resources', 'button'), '应用筛选');
    const empty = await a.responseSince(emptyMark, 'GET', tenantApi(alpha, 'resources'), 200, null);
    const emptyQuery = resourceQuery(empty, { ...baseFilter, status: 'STOPPED' });
    await waitFor(() => a.evaluate(
      (selector, table) => document.querySelector(selector)?.textContent.includes('没有符合筛选条件的资源')
        && !document.querySelector(table), at('resources', '[role="status"]'), at('resources', 'tbody tr')),
    'combined-resource-no-match-not-rendered');
    const cleared = a.mark();
    await a.click(at('resources', 'button'), '清空筛选');
    const clear = await a.responseSince(cleared, 'GET', tenantApi(alpha, 'resources'), 200, null);
    const clearQuery = resourceQuery(clear, {});
    await waitFor(async () => sameSet((await rows(a, 'resources')).map(row => row[1]),
      first.items.map(item => item.externalResourceId)), 'cleared-filter-not-rendered');
    return { first: 20, second: 1, unique: 21,
      requestQueries: { more: moreQuery, running: runningQuery, stopped: emptyQuery, cleared: clearQuery },
      northRunning: ['vm-001'], northStopped: [], clearFirstPage: 20 };
  });

  await run('A08', a, async active => {
    failed = await terminal(a, await submit(a, failAccount), 'FAILED', 1);
    check(failed.failureCode === 'CLOUD_READ_FAILED' && failed.retryable
      && failed.requestedByUserId === users.A.userId, 'initial-failure-not-retryable');
    active(b);
    await chooseTenant(b, alpha, 'ADMIN');
    const mark = b.mark();
    await b.click(at('jobs', 'tbody button'), '重试任务', failed.syncJobId);
    await b.responseSince(mark, 'POST', tenantApi(alpha, 'sync-jobs/' + failed.syncJobId + '/retry'), 200);
    retried = await terminal(b, failed, 'FAILED', failed.executionNumber + 1);
    const { items } = await list(b, alpha, 'sync-jobs');
    check(retried.failureCode === 'CLOUD_READ_FAILED'
      && items.filter(item => item.cloudAccountId === failAccount.id).length === 1
      && (await list(b, alpha, 'resources', '?cloudAccountId=' + failAccount.id)).items.length === 0,
    'retry-duplicated-task-or-resources');
    return { retryHttp: 200, first: jobEvidence(failed), second: jobEvidence(retried) };
  });

  await run('A09', b, async () => {
    const auditA = await list(b, alpha, 'audit-logs');
    check(auditA.nextCursor === null && auditA.items.length === 9
      && auditA.items.every(row => row.tenantId === alpha), 'alpha-audit-count-or-isolation');
    const user = (actorUserId, requestedByUserId, executionNumber = null) => ({
      actorType: 'USER', actorUserId, requestedByUserId, executionNumber, outcome: 'SUCCEEDED', reasonCode: null,
    });
    const system = (job, outcome, reasonCode) => ({
      actorType: 'SYSTEM', actorUserId: null, requestedByUserId: job.requestedByUserId,
      executionNumber: job.executionNumber, outcome, reasonCode,
    });
    const retry = uniqueAudit(auditA, alpha, 'SYNC_JOB_RETRIED', 'SYNC_JOB', retried.syncJobId,
      failed.executionNumber, user(users.B.userId, users.A.userId, failed.executionNumber));
    for (const job of [failed, retried]) {
      uniqueAudit(auditA, alpha, 'SYNC_EXECUTION_FAILED', 'SYNC_JOB', job.syncJobId, job.executionNumber,
        system(job, 'FAILED', 'CLOUD_READ_FAILED'));
      check(!auditA.items.some(row => row.action === 'SYNC_EXECUTION_SUCCEEDED' && row.targetType === 'SYNC_JOB'
        && row.targetId === job.syncJobId && row.executionNumber === job.executionNumber), 'failed-round-has-success-audit');
    }
    await b.click(at('audit', '.resource-heading button'), '刷新审计记录');
    await waitFor(async () => (await rows(b, 'audit')).find(row => row[2] === '手动重试任务'
      && row[3] === '同步任务 #' + retried.syncJobId
      && row[1].includes('用户 #' + users.B.userId)
      && row[1].includes('原任务发起人 #' + users.A.userId)), 'retry-audit-not-rendered');
    await chooseTenant(b, beta, 'ADMIN');
    const auditB = await list(b, beta, 'audit-logs');
    check(auditB.nextCursor === null && auditB.items.length === 3
      && auditB.items.every(row => row.tenantId === beta), 'beta-audit-count-or-isolation');
    for (const [page, creates, retries] of [[auditA, 2, 1], [auditB, 1, 0]]) {
      check(page.items.filter(row => row.action === 'SYNC_JOB_CREATED').length === creates
        && page.items.filter(row => row.action === 'SYNC_JOB_RETRIED').length === retries, 'extra-create-or-retry-audit');
    }
    const fixtureAccount = { id: fixture.pageAccountId, tenant: alpha };
    for (const [account, page, actor] of [
      [fixtureAccount, auditA, users.A], [normalA, auditA, users.A],
      [failAccount, auditA, users.A], [normalB, auditB, users.B],
    ]) {
      uniqueAudit(page, account.tenant, 'CLOUD_ACCOUNT_REGISTERED', 'CLOUD_ACCOUNT', account.id, undefined,
        user(actor.userId, null));
    }
    for (const [job, page] of [[syncedA, auditA], [syncedB, auditB], [failed, auditA]]) {
      uniqueAudit(page, job.tenantId, 'SYNC_JOB_CREATED', 'SYNC_JOB', job.syncJobId, undefined,
        user(job.requestedByUserId, job.requestedByUserId));
    }
    for (const [job, page] of [[syncedA, auditA], [syncedB, auditB]]) {
      uniqueAudit(page, job.tenantId, 'SYNC_EXECUTION_SUCCEEDED', 'SYNC_JOB', job.syncJobId, job.executionNumber,
        system(job, 'SUCCEEDED', null));
    }
    return { alphaAuditCount: auditA.items.length, betaAuditCount: auditB.items.length,
      retryAuditId: retry.auditLogId, actor: retry.actorUserId, originalRequester: retry.requestedByUserId };
  });

  await run('A10', a, async () => {
    const mark = a.mark();
    await a.click('button', '退出登录');
    await a.responseSince(mark, 'POST', '/api/v1/auth/logout', 204);
    await waitFor(() => a.evaluate(() => !!document.querySelector('#password') && !document.querySelector('#tenant')),
      'login-page-not-restored');
    const protectedRead = await api(a, '/api/v1/auth/me/tenants');
    check(protectedRead.status === 401 && protectedRead.data.code === 'AUTHENTICATION_REQUIRED', 'expected-post-logout-401');
    return { logout: 204, protectedRead: 401 };
  });
}

try {
  await main();
} catch (error) {
  if (!Object.values(result).some(row => row.status === 'FAIL')) {
    setupError = error instanceof SmokeFailure ? error.message : 'unexpected-setup-failure';
  }
} finally {
  const closed = await Promise.allSettled(browserPages.map(page => page.close()));
  if (closed.some(entry => entry.status === 'rejected')) teardownError = 'browser-close-failure';
  const passed = !setupError && !teardownError && Object.values(result).every(row => row.status === 'PASS');
  try {
    await writeFile(join(output, 'smoke-result.json'), JSON.stringify({
      passed, setupError, teardownError, sessions: browserPages.map(page => ({ actor: page.actor, pid: page.pid })),
      scenarios: result,
    }, null, 2) + '\n');
  } catch {
    console.error('SMOKE_REPORT_WRITE_FAILURE');
    process.exitCode = 1;
  }
  for (const [id, row] of Object.entries(result)) console.log(id + ' ' + row.status);
  if (!passed) process.exitCode = 1;
}
