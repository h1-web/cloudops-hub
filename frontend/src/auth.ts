export type CurrentUser = { userId: number; username: string }
export type MyTenant = { tenantId: string; code: string; displayName: string }
export type CreateTenantInput = { code: string; displayName: string }
export type TenantRole = 'ADMIN' | 'MEMBER'
export const WORKSPACE_REQUEST_TIMEOUT_MS = 10_000
export type CloudAccount = {
  tenantId: string
  cloudAccountId: string
  provider: string
  externalAccountId: string
  displayName: string
  createdAt: string
}
type CloudAccountPage = { items: CloudAccount[]; nextCursor: string | null }
type CloudAccountInput = { externalAccountId: string; displayName: string }
type AddedTenantMember = { tenantId: string; username: string; role: 'MEMBER' }
export type CloudResource = {
  tenantId: string
  resourceId: string
  cloudAccountId: string
  accountDisplayName: string
  resourceType: 'VM_INSTANCE'
  externalResourceId: string
  displayName: string
  region: string
  status: 'RUNNING' | 'STOPPED' | 'UNKNOWN'
  lastSeenAt: string
}
export type CloudResourceFilters = { cloudAccountId?: string; region?: string; status?: CloudResource['status'] }
type CloudResourceQuery = CloudResourceFilters & { beforeId?: string }
type CloudResourcePage = { items: CloudResource[]; nextCursor: string | null }
const syncJobStatuses = ['PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED'] as const
export type SyncJob = {
  syncJobId: string
  tenantId: string
  cloudAccountId: string
  status: typeof syncJobStatuses[number]
  createdAt: string
  finishedAt: string | null
  resourceCount: number | null
  failureCode: string | null
  executionNumber: number
  retryable: boolean
}

export type AuditLogItem = {
  auditLogId: string
  tenantId: string
  occurredAt: string
  actorType: 'USER' | 'SYSTEM'
  actorUserId: string | null
  action: string
  targetType: 'CLOUD_ACCOUNT' | 'SYNC_JOB' | 'TENANT' | 'TENANT_MEMBER'
  targetId: string
  requestedByUserId: string | null
  executionNumber: number | null
  outcome: 'SUCCEEDED' | 'FAILED'
  reasonCode: string | null
}

export type AuditLogPage = { items: AuditLogItem[]; nextCursor: string | null }

type CsrfToken = { headerName: string; token: string }

export class AuthApiError extends Error {
  constructor(readonly status: number, readonly code?: string) {
    super(code ?? `HTTP ${status}`)
  }
}

async function apiRequest(path: string, options: RequestInit = {}) {
  const response = await fetch(`/api/v1${path}`, {
    ...options,
    credentials: 'same-origin',
    cache: 'no-store',
  })
  if (!response.ok) {
    const error: { code?: string } | null = await response.json().catch(() => null)
    throw new AuthApiError(response.status, error?.code)
  }
  return response
}

async function csrfHeaders(signal?: AbortSignal) {
  const response = await apiRequest('/auth/csrf', { signal })
  const { headerName, token }: CsrfToken = await response.json()
  return { [headerName]: token }
}

export async function readSession(signal?: AbortSignal): Promise<CurrentUser | null> {
  try {
    const response = await apiRequest('/auth/me', { signal })
    return await response.json()
  } catch (error) {
    if (error instanceof AuthApiError && error.status === 401) return null
    throw error
  }
}

export async function readMyTenants(signal: AbortSignal): Promise<MyTenant[]> {
  const response = await apiRequest('/auth/me/tenants', { signal })
  const { items }: { items: MyTenant[] } = await response.json()
  return items
}

export async function createTenant({ code, displayName }: CreateTenantInput, signal: AbortSignal): Promise<MyTenant> {
  const response = await apiRequest('/tenants', {
    method: 'POST',
    signal,
    headers: { 'Content-Type': 'application/json', ...await csrfHeaders(signal) },
    body: JSON.stringify({ code, displayName }),
  })
  const created: MyTenant = await response.json()
  if (response.status !== 201 || typeof created.tenantId !== 'string' || !/^[1-9][0-9]*$/.test(created.tenantId)) {
    throw new Error('Unexpected tenant creation response')
  }
  return created
}

export async function readTenantRole(tenantId: string, signal: AbortSignal): Promise<TenantRole> {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/members/me`, { signal })
  const { role } = await response.json()
  if (role !== 'ADMIN' && role !== 'MEMBER') throw new Error('Unexpected tenant role')
  return role
}

export async function addTenantMember(tenantId: string, username: string, signal: AbortSignal): Promise<AddedTenantMember> {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/members`, {
    method: 'POST',
    signal,
    headers: { 'Content-Type': 'application/json', ...await csrfHeaders(signal) },
    body: JSON.stringify({ username }),
  })
  const member: AddedTenantMember = await response.json()
  if (response.status !== 201 || member?.tenantId !== tenantId || typeof member.username !== 'string' || member.role !== 'MEMBER') {
    throw new Error('Unexpected tenant member response')
  }
  return member
}

export async function readCloudAccounts(tenantId: string, beforeId: string | undefined, signal: AbortSignal): Promise<CloudAccountPage> {
  const query = beforeId === undefined ? '' : `?${new URLSearchParams({ beforeId })}`
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/cloud-accounts${query}`, { signal })
  const page: CloudAccountPage = await response.json()
  if (!Array.isArray(page.items) || (page.nextCursor !== null && typeof page.nextCursor !== 'string')) {
    throw new Error('Unexpected cloud accounts response')
  }
  return page
}

export async function registerCloudAccount(tenantId: string, { externalAccountId, displayName }: CloudAccountInput,
  signal: AbortSignal): Promise<void> {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/cloud-accounts`, {
    method: 'POST',
    signal,
    headers: { 'Content-Type': 'application/json', ...await csrfHeaders(signal) },
    body: JSON.stringify({ provider: 'MOCK', externalAccountId, displayName }),
  })
  if (response.status !== 201) throw new Error('Unexpected cloud account registration response')
}

export async function submitSyncJob(tenantId: string, cloudAccountId: string, key: string, signal: AbortSignal) {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/cloud-accounts/${encodeURIComponent(cloudAccountId)}/sync-jobs`, {
    method: 'POST', signal, headers: { 'Idempotency-Key': key, ...await csrfHeaders(signal) },
  })
  const job = await response.json()
  if ((response.status !== 200 && response.status !== 201) || job?.tenantId !== tenantId
    || job.cloudAccountId !== cloudAccountId || typeof job.syncJobId !== 'string') {
    throw new Error('Unexpected sync job submission response')
  }
}

export async function readSyncJobs(tenantId: string, signal: AbortSignal): Promise<SyncJob[]> {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/sync-jobs`, { signal })
  const page: { items: SyncJob[] } = await response.json()
  if (!Array.isArray(page?.items) || page.items.some((job) => job?.tenantId !== tenantId
    || typeof job.syncJobId !== 'string' || typeof job.cloudAccountId !== 'string'
    || !syncJobStatuses.includes(job.status) || !Number.isInteger(job.executionNumber)
    || job.executionNumber < 0 || typeof job.retryable !== 'boolean')) {
    throw new Error('Unexpected sync job list response')
  }
  return page.items
}

export async function retrySyncJob(tenantId: string, job: SyncJob, signal: AbortSignal): Promise<void> {
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/sync-jobs/${encodeURIComponent(job.syncJobId)}/retry`, {
    method: 'POST', signal,
    headers: { 'Content-Type': 'application/json', ...await csrfHeaders(signal) },
    body: JSON.stringify({ executionNumber: job.executionNumber }),
  })
  const result = await response.json()
  if (result?.syncJobId !== job.syncJobId || result.executionNumber !== job.executionNumber || result.status !== 'PENDING') {
    throw new Error('Unexpected sync job retry response')
  }
}

export async function readCloudResources(tenantId: string, { cloudAccountId, region, status, beforeId }: CloudResourceQuery,
  signal: AbortSignal): Promise<CloudResourcePage> {
  const parameters = new URLSearchParams()
  if (cloudAccountId !== undefined) parameters.set('cloudAccountId', cloudAccountId)
  if (region !== undefined) parameters.set('region', region)
  if (status !== undefined) parameters.set('status', status)
  if (beforeId !== undefined) parameters.set('beforeId', beforeId)
  const query = parameters.size === 0 ? '' : `?${parameters}`
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/resources${query}`, { signal })
  const page: CloudResourcePage = await response.json()
  if (!Array.isArray(page?.items) || (page.nextCursor !== null && typeof page.nextCursor !== 'string')
    || page.items.some((item) => item?.tenantId !== tenantId || typeof item.resourceId !== 'string'
      || typeof item.cloudAccountId !== 'string' || !Number.isFinite(Date.parse(item.lastSeenAt)))) {
    throw new Error('Unexpected cloud resource response')
  }
  return page
}

function isAuditId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value)
    && (value.length < 19 || value <= '9223372036854775807')
}

function isAuditLogItem(value: unknown, tenantId: string): value is AuditLogItem {
  if (value === null || typeof value !== 'object') return false
  const item = value as Partial<AuditLogItem>
  const validActor = item.actorType === 'SYSTEM' ? item.actorUserId === null
    : item.actorType === 'USER' && isAuditId(item.actorUserId)
  return item.tenantId === tenantId && isAuditId(item.auditLogId) && isAuditId(item.targetId)
    && validActor && (item.requestedByUserId === null || isAuditId(item.requestedByUserId))
    && typeof item.occurredAt === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,6})?Z$/.test(item.occurredAt)
    && Number.isFinite(Date.parse(item.occurredAt))
    && typeof item.action === 'string' && item.action.length > 0
    && (item.targetType === 'CLOUD_ACCOUNT' || item.targetType === 'SYNC_JOB'
      || item.targetType === 'TENANT' || item.targetType === 'TENANT_MEMBER')
    && (item.executionNumber === null || (typeof item.executionNumber === 'number'
      && Number.isInteger(item.executionNumber) && item.executionNumber > 0))
    && (item.outcome === 'SUCCEEDED' || item.outcome === 'FAILED')
    && (item.reasonCode === null || (typeof item.reasonCode === 'string' && item.reasonCode.length > 0))
}

export type AuditLogFilters = {
  action?: string
  outcome?: AuditLogItem['outcome']
  targetType?: AuditLogItem['targetType']
  occurredFrom?: string
  occurredTo?: string
}

export async function readAuditLogs(tenantId: string, beforeId: string | undefined, signal: AbortSignal,
  filters: AuditLogFilters = {}): Promise<AuditLogPage> {
  const parameters = new URLSearchParams()
  if (beforeId !== undefined) parameters.set('beforeId', beforeId)
  if (filters.action !== undefined) parameters.set('action', filters.action)
  if (filters.outcome !== undefined) parameters.set('outcome', filters.outcome)
  if (filters.targetType !== undefined) parameters.set('targetType', filters.targetType)
  if (filters.occurredFrom !== undefined) parameters.set('occurredFrom', filters.occurredFrom)
  if (filters.occurredTo !== undefined) parameters.set('occurredTo', filters.occurredTo)
  const query = parameters.size === 0 ? '' : `?${parameters}`
  const response = await apiRequest(`/tenants/${encodeURIComponent(tenantId)}/audit-logs${query}`, { signal })
  const page = await response.json()
  if (!Array.isArray(page?.items) || page.items.some((item: unknown) => !isAuditLogItem(item, tenantId))
    || (page.nextCursor !== null && (!isAuditId(page.nextCursor) || page.items.at(-1)?.auditLogId !== page.nextCursor))) {
    throw new Error('Unexpected audit log response')
  }
  return page
}

export async function signIn(username: string, password: string): Promise<CurrentUser> {
  const response = await apiRequest('/auth/login', {
    method: 'POST',
    headers: await csrfHeaders(),
    body: new URLSearchParams({ username, password }),
  })
  return await response.json()
}

export async function signOut() {
  await apiRequest('/auth/logout', { method: 'POST', headers: await csrfHeaders() })
}
