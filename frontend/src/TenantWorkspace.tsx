import { Building2, ShieldCheck } from 'lucide-react'
import { useCallback, useEffect, useLayoutEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { AuthApiError, readMyTenants, readTenantRole, WORKSPACE_REQUEST_TIMEOUT_MS } from './auth'
import type { MyTenant, TenantRole } from './auth'
import { AddTenantMemberForm } from './AddTenantMemberForm'
import { AuditLogsPanel } from './AuditLogsPanel'
import { CloudAccountsPanel } from './CloudAccountsPanel'
import { CloudResourcesPanel } from './CloudResourcesPanel'
import { CreateTenantForm } from './CreateTenantForm'
import { SyncJobsPanel } from './SyncJobsPanel'

type TenantListState = { status: 'loading' | 'failed'; createdTenantId?: string }
  | { status: 'ready'; items: MyTenant[]; selectedTenantId?: string }
type RoleState = { autoRechecked: boolean } & (
  { status: 'loading' | 'failed' | 'forbidden' | 'adminDenied' | 'timedOut' } | { status: 'ready'; role: TenantRole }
)

export function TenantWorkspace({ onSessionExpired }: { onSessionExpired: () => void }) {
  const [tenants, setTenants] = useState<TenantListState>({ status: 'loading' })
  const [accountRevision, setAccountRevision] = useState(0)
  const [syncRevision, setSyncRevision] = useState(0)

  useEffect(() => {
    if (tenants.status !== 'loading') return

    const request = new AbortController()
    const { createdTenantId } = tenants
    function complete(next: TenantListState) {
      if (!request.signal.aborted) setTenants((current) => current === tenants ? next : current)
    }

    readMyTenants(request.signal).then(
      (items) => {
        if (createdTenantId !== undefined && !items.some(({ tenantId }) => tenantId === createdTenantId)) {
          complete({ status: 'failed', createdTenantId })
          return
        }
        complete({ status: 'ready', items, selectedTenantId: createdTenantId })
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else complete({ status: 'failed', createdTenantId })
      },
    )
    return () => request.abort()
  }, [tenants, onSessionExpired])

  const activeTenant = tenants.status === 'ready'
    ? tenants.items.find(({ tenantId }) => tenantId === tenants.selectedTenantId) ?? tenants.items[0]
    : undefined
  const createdTenantId = tenants.status === 'ready' ? undefined : tenants.createdTenantId
  const awaitingList = createdTenantId !== undefined

  return (
    <>
      <CreateTenantForm awaitingList={awaitingList} onSessionExpired={onSessionExpired}
        onCreated={(tenantId) => setTenants({ status: 'loading', createdTenantId: tenantId })} />
      {activeTenant && tenants.status === 'ready' ? (
        <>
          <TenantAccessPanel key={`access:${activeTenant.tenantId}`} tenantId={activeTenant.tenantId} onSessionExpired={onSessionExpired}
            onAccountRegistered={() => setAccountRevision((value) => value + 1)} selector={(
            <div className="context-item">
              <span className="context-icon" aria-hidden="true"><Building2 size={21} /></span>
              <div className="context-content">
                <label htmlFor="tenant">当前企业</label>
                <select id="tenant" value={activeTenant.tenantId} onChange={(event) => {
                  const selectedTenantId = event.target.value
                  setTenants((current) => current.status === 'ready' ? { ...current, selectedTenantId } : current)
                }}>
                  {tenants.items.map((tenant) => (
                    <option key={tenant.tenantId} value={tenant.tenantId}>{tenant.displayName}</option>
                  ))}
                </select>
              </div>
            </div>
            )}>
            {(canAdmin, onAdminDenied) => (
              <>
                <SyncJobsPanel tenantId={activeTenant.tenantId} revision={syncRevision} canAdmin={canAdmin}
                  onRefresh={() => setSyncRevision((value) => value + 1)} onSessionExpired={onSessionExpired} />
                {canAdmin && <AuditLogsPanel tenantId={activeTenant.tenantId} onSessionExpired={onSessionExpired}
                  onAdminDenied={onAdminDenied} />}
                <CloudResourcesPanel tenantId={activeTenant.tenantId} accountRevision={accountRevision}
                  refreshRevision={syncRevision} onSessionExpired={onSessionExpired} />
              </>
            )}
          </TenantAccessPanel>
        </>
      ) : (
        <section className="resource-panel" aria-label="所属企业">
          <div className="empty-state">
            <span className="empty-icon" aria-hidden="true"><Building2 size={28} strokeWidth={1.7} /></span>
            {tenants.status === 'loading' ? (
              <p role="status">{awaitingList ? '企业已创建，正在刷新列表…' : '正在加载所属企业…'}</p>
            ) : tenants.status === 'failed' ? (
              <>
                <p role="alert">{awaitingList ? '企业已创建，列表加载失败' : '无法加载所属企业。'}</p>
                <button type="button" className="session-button" onClick={() => setTenants({ status: 'loading', createdTenantId })}>
                  {awaitingList ? '重试刷新' : '重试企业列表'}
                </button>
              </>
            ) : <p role="status">你还未加入任何企业。</p>}
          </div>
        </section>
      )}
    </>
  )
}

function TenantAccessPanel({ tenantId, onSessionExpired, onAccountRegistered, selector, children }: {
  tenantId: string; onSessionExpired: () => void; onAccountRegistered: () => void
  selector: ReactNode; children: (canAdmin: boolean, onAdminDenied: () => void) => ReactNode
}) {
  const [state, setState] = useState<RoleState>({ status: 'loading', autoRechecked: false })
  const canAdmin = state.status === 'ready' && state.role === 'ADMIN'

  const onAdminDenied = useCallback(() => {
    setState((current) => {
      if (current.status !== 'ready' || current.role !== 'ADMIN') return current
      return { status: current.autoRechecked ? 'adminDenied' : 'loading', autoRechecked: true }
    })
  }, [])

  useLayoutEffect(() => {
    if (state.status !== 'loading') return
    const request = new AbortController()
    const deadline = AbortSignal.timeout(WORKSPACE_REQUEST_TIMEOUT_MS)
    const signal = AbortSignal.any([request.signal, deadline])
    function complete(next: RoleState) {
      if (!request.signal.aborted) setState((current) => current === state ? next : current)
    }

    readTenantRole(tenantId, signal)
      .then((role) => {
        signal.throwIfAborted()
        complete({ status: 'ready', role, autoRechecked: state.autoRechecked })
      })
      .catch((error: unknown) => {
        if (request.signal.aborted) return
        if (deadline.aborted) complete({ status: 'timedOut', autoRechecked: state.autoRechecked })
        else if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else complete({
          status: error instanceof AuthApiError && error.status === 403 ? 'forbidden' : 'failed',
          autoRechecked: state.autoRechecked,
        })
      })
    return () => request.abort()
  }, [state, onSessionExpired, tenantId])

  return (
    <>
      <section className="context-panel" aria-label="企业与角色">
      {selector}
      <div className="context-item">
        <span className="context-icon" aria-hidden="true"><ShieldCheck size={22} /></span>
        <div className="context-content">
          <p className="context-label">当前角色</p>
          <div className="role" aria-live="polite">
            {state.status === 'loading' && <span>正在查询角色…</span>}
            {state.status === 'ready' && (
              <>
                <strong>{state.role === 'ADMIN' ? '管理员' : '普通成员'}</strong>
                <span className="role-badge">{state.role}</span>
              </>
            )}
            {state.status === 'forbidden' && <span>你无权访问此企业。</span>}
            {(state.status === 'failed' || state.status === 'adminDenied' || state.status === 'timedOut') && (
              <>
                <span>{state.status === 'timedOut' ? '角色查询超时，请重试。'
                  : state.status === 'adminDenied' ? '管理员操作仍被拒绝，请重新查询角色。' : '无法查询角色。'}</span>
                <button className="session-button" type="button"
                  onClick={() => setState({ status: 'loading', autoRechecked: false })}>重试角色查询</button>
              </>
            )}
          </div>
        </div>
      </div>
      {canAdmin && (
        <AddTenantMemberForm tenantId={tenantId} onSessionExpired={onSessionExpired} onAdminDenied={onAdminDenied} />
      )}
      {state.status === 'ready' && (
        <CloudAccountsPanel tenantId={tenantId} canRegister={canAdmin}
          onSessionExpired={onSessionExpired} onAccountRegistered={onAccountRegistered} />
      )}
      </section>
      {state.status === 'ready' && children(canAdmin, onAdminDenied)}
    </>
  )
}
