import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'

type FixtureUser = { username: string; userId: string }
type Fixture = { alpha: string; beta: string; pageAccountId: string; users: { A: FixtureUser; B: FixtureUser } }

const fixtureFile = process.env.E2E_FIXTURE_FILE
if (!fixtureFile) throw new Error('E2E_FIXTURE_FILE is required (path to fixture.json from SeedSmokeFixtures)')
const fixture: Fixture = JSON.parse(readFileSync(fixtureFile, 'utf8'))
const loginA = process.env.CLOUDOPS_SMOKE_LOGIN_A
const loginB = process.env.CLOUDOPS_SMOKE_LOGIN_B
if (!loginA || !loginB) throw new Error('CLOUDOPS_SMOKE_LOGIN_A and CLOUDOPS_SMOKE_LOGIN_B are required')

function panel(page: Page, labelledBy: string) {
  return page.locator(`section[aria-labelledby="${labelledBy}"]`)
}

async function signIn(page: Page, username: string, password: string) {
  await page.goto('/')
  await page.locator('#username').fill(username)
  await page.locator('#password').fill(password)
  await page.locator('.login-submit').click()
  await expect(page.locator('#tenant')).toBeVisible({ timeout: 30_000 })
  await expect(page.locator('#password')).toHaveCount(0)
}

async function chooseTenant(page: Page, tenantId: string, expectedRole: 'ADMIN' | 'MEMBER') {
  await page.locator('#tenant').selectOption(tenantId)
  await expect(page.locator('.role .role-badge')).toHaveText(expectedRole, { timeout: 15_000 })
}

async function registerAccount(page: Page, externalAccountId: string, displayName: string) {
  await page.locator('#external-account-id').fill(externalAccountId)
  await page.locator('#cloud-account-display-name').fill(displayName)
  await panel(page, 'cloud-account-title').locator('button[type="submit"]').click()
  await expect(panel(page, 'cloud-account-title').locator('tbody')).toContainText(externalAccountId, { timeout: 15_000 })
}

async function startSync(page: Page, externalAccountId: string) {
  const row = panel(page, 'cloud-account-title').locator('tbody tr', { hasText: externalAccountId })
  await row.getByRole('button', { name: '发起同步' }).click()
  await expect(row).toContainText('同步任务已提交', { timeout: 15_000 })
}

async function refreshJobsUntil(
  page: Page,
  predicate: (cells: string[]) => boolean,
  timeout = 60_000,
) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    await panel(page, 'sync-jobs-title').getByRole('button', { name: '刷新任务与资源' }).click()
    const rows = panel(page, 'sync-jobs-title').locator('tbody tr')
    const count = await rows.count()
    for (let i = 0; i < count; i++) {
      const cells = await rows.nth(i).locator('td').allInnerTexts()
      if (predicate(cells)) return rows.nth(i)
    }
    await page.waitForTimeout(1500)
  }
  throw new Error('sync job did not reach the expected state in time')
}

test.describe('CloudOps Hub smoke (Playwright, CI)', () => {
  test('A01 login and session survives reload', async ({ page }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await page.reload()
    await expect(page.locator('#tenant')).toBeVisible({ timeout: 30_000 })
    await expect(page.locator('#password')).toHaveCount(0)
  })

  test('A02 tenant switching shows the real role per tenant', async ({ page }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.alpha, 'ADMIN')
    await chooseTenant(page, fixture.beta, 'MEMBER')
  })

  test('A04 register a mock cloud account', async ({ page }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.alpha, 'ADMIN')
    await registerAccount(page, 'e2e-acct-a', 'E2E 模拟云账号')
  })

  test('A05/A06 sync both tenants and keep same-named vm-001 isolated', async ({ page, browser }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.alpha, 'ADMIN')
    await registerAccount(page, 'mock-acct-a', '甲冒烟账号')
    await startSync(page, 'mock-acct-a')
    await refreshJobsUntil(page, cells => (cells[2] ?? '').includes('成功'))
    await expect(panel(page, 'tenant-resource-title')).toContainText('甲-网关', { timeout: 20_000 })
    await expect(panel(page, 'tenant-resource-title')).toContainText('vm-001')

    const betaContext = await browser.newContext()
    const betaPage = await betaContext.newPage()
    try {
      await signIn(betaPage, fixture.users.B.username, loginB)
      await chooseTenant(betaPage, fixture.beta, 'ADMIN')
      await registerAccount(betaPage, 'mock-acct-b', '乙冒烟账号')
      await startSync(betaPage, 'mock-acct-b')
      await refreshJobsUntil(betaPage, cells => (cells[2] ?? '').includes('成功'))
      await expect(panel(betaPage, 'tenant-resource-title')).toContainText('乙-应用', { timeout: 20_000 })
      await expect(panel(betaPage, 'tenant-resource-title')).not.toContainText('甲-网关')
    } finally {
      await betaContext.close()
    }
  })

  test('A03 member cannot see admin controls and the server rejects', async ({ page, request }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.beta, 'MEMBER')
    await expect(panel(page, 'audit-logs-title')).toHaveCount(0)
    await expect(page.locator('#member-add-title')).toHaveCount(0)
    await expect(page.locator('#external-account-id')).toHaveCount(0)

    const csrf = await request.get('/api/v1/auth/csrf')
    const { headerName, token } = await csrf.json()
    const denied = await request.post(`/api/v1/tenants/${fixture.beta}/cloud-accounts`, {
      headers: { [headerName]: token, 'Content-Type': 'application/json' },
      data: { provider: 'MOCK', externalAccountId: 'e2e-denied', displayName: '应拒绝' },
    })
    expect(denied.status()).toBe(403)
    expect((await denied.json()).code).toBe('TENANT_ADMIN_REQUIRED')
  })

  test('A07 resource pagination shows 20 then the rest and supports load more', async ({ page }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.alpha, 'ADMIN')
    const table = panel(page, 'tenant-resource-title').locator('tbody tr')
    await expect(table).toHaveCount(20, { timeout: 20_000 })
    const loadMore = panel(page, 'tenant-resource-title').getByRole('button', { name: '加载更多' })
    await expect(loadMore).toBeVisible()
    await loadMore.click()
    await expect(table).toHaveCount(21, { timeout: 20_000 })
  })

  test('A08/A09 failed job retry and audit show actor and original requester', async ({ page }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await chooseTenant(page, fixture.alpha, 'ADMIN')
    await registerAccount(page, 'mock-acct-fail', '甲失败模拟云账号')
    await startSync(page, 'mock-acct-fail')
    const failedRow = await refreshJobsUntil(page, cells =>
      (cells[2] ?? '').includes('失败') && (cells[2] ?? '').includes('读取云资源失败'))
    await failedRow.getByRole('button', { name: '重试任务' }).click()
    await expect(panel(page, 'sync-jobs-title')).toContainText('同步任务已重新排队', { timeout: 15_000 })
    await refreshJobsUntil(page, cells => (cells[2] ?? '').includes('失败') && (cells[3] ?? '') === '2')

    const audit = panel(page, 'audit-logs-title')
    await audit.getByRole('button', { name: /刷新审计记录|重试审计记录/ }).click()
    await expect(audit).toContainText('手动重试任务', { timeout: 20_000 })
    await expect(audit).toContainText('原任务发起人')
    await expect(audit).toContainText('同步执行失败')
  })

  test('A10 logout ends the session and protected requests return 401', async ({ page, request }) => {
    await signIn(page, fixture.users.A.username, loginA)
    await page.getByRole('button', { name: /退出登录/ }).click()
    await expect(page.locator('#username')).toBeVisible({ timeout: 15_000 })
    const me = await request.get('/api/v1/auth/me')
    expect(me.status()).toBe(401)
  })
})
