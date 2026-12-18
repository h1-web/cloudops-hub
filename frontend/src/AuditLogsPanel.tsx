import { useCallback, useLayoutEffect, useRef, useState } from 'react'
import { AuthApiError, readAuditLogs } from './auth'
import type { AuditLogItem } from './auth'

type LoadError = 'failed' | 'timedOut'
type State = { status: 'loading' | 'forbidden' | LoadError }
  | { status: 'ready'; items: AuditLogItem[]; nextCursor: string | null; more: 'idle' | 'loading' | LoadError }
type Props = { tenantId: string; onSessionExpired: () => void; onAdminDenied: () => void }
type AuditRequest = { controller: AbortController; firstPage: boolean; timer: number }

const AUDIT_REQUEST_TIMEOUT_MS = 10_000

const actionLabels = new Map([
  ['CLOUD_ACCOUNT_REGISTERED', '云账号登记'],
  ['TENANT_CREATED', '创建企业'],
  ['TENANT_MEMBER_ADDED', '添加企业成员'],
  ['SYNC_JOB_CREATED', '创建同步任务'],
  ['SYNC_JOB_RETRIED', '手动重试任务'],
  ['SYNC_EXECUTION_SUCCEEDED', '同步执行成功'],
  ['SYNC_EXECUTION_FAILED', '同步执行失败'],
  ['SYNC_EXECUTION_INTERRUPTED', '同步执行中断'],
])
const targetLabels = new Map([
  ['CLOUD_ACCOUNT', '云账号'],
  ['SYNC_JOB', '同步任务'],
  ['TENANT', '企业'],
  ['TENANT_MEMBER', '成员关系'],
])
const reasonLabels = new Map([
  ['REQUESTER_NOT_ADMIN', '发起人已无管理员权限'],
  ['CLOUD_ACCOUNT_NOT_FOUND', '云账号不可用'],
  ['CLOUD_READ_FAILED', '读取云资源失败'],
  ['SYNC_EXECUTION_FAILED', '同步执行失败'],
  ['SYNC_EXECUTION_INTERRUPTED', '执行中断或超过有效期'],
])

export function AuditLogsPanel({ tenantId, onSessionExpired, onAdminDenied }: Props) {
  const [state, setState] = useState<State>({ status: 'loading' })
  const activeRequest = useRef<AuditRequest | null>(null)

  const cancelActiveRequest = useCallback(() => {
    const request = activeRequest.current
    if (!request) return
    activeRequest.current = null
    window.clearTimeout(request.timer)
    request.controller.abort()
  }, [])

  const loadPage = useCallback(async (beforeId?: string) => {
    const firstPage = beforeId === undefined
    const pending = activeRequest.current
    if (pending && (!firstPage || pending.firstPage)) return
    cancelActiveRequest()
    const request: AuditRequest = { controller: new AbortController(), firstPage, timer: 0 }
    activeRequest.current = request
    const { signal } = request.controller
    if (firstPage) setState({ status: 'loading' })
    else setState((current) => current.status === 'ready' ? { ...current, more: 'loading' } : current)

    function showError(error: LoadError) {
      if (firstPage) setState({ status: error })
      else setState((current) => current.status === 'ready' ? { ...current, more: error } : current)
    }

    request.timer = window.setTimeout(() => {
      if (activeRequest.current !== request) return
      // Publish the timeout here. The resulting fetch abort follows the silent cancellation path.
      cancelActiveRequest()
      showError('timedOut')
    }, AUDIT_REQUEST_TIMEOUT_MS)

    try {
      const page = await readAuditLogs(tenantId, beforeId, signal)
      if (signal.aborted || activeRequest.current !== request) return
      setState((current) => ({
        status: 'ready', items: !firstPage && current.status === 'ready' ? [...current.items, ...page.items] : page.items,
        nextCursor: page.nextCursor, more: 'idle',
      }))
    } catch (error) {
      if (signal.aborted || activeRequest.current !== request) return
      if (error instanceof AuthApiError && error.status === 401) {
        setState({ status: 'loading' })
        onSessionExpired()
      } else if (error instanceof AuthApiError && error.status === 403) {
        setState({ status: 'forbidden' })
        onAdminDenied()
      } else {
        showError('failed')
      }
    } finally {
      window.clearTimeout(request.timer)
      if (activeRequest.current === request) activeRequest.current = null
    }
  }, [cancelActiveRequest, onAdminDenied, onSessionExpired, tenantId])

  useLayoutEffect(() => {
    void loadPage()
    return cancelActiveRequest
  }, [cancelActiveRequest, loadPage])

  return (
    <section className="resource-panel" aria-labelledby="audit-logs-title">
      <div className="resource-heading">
        <h2 id="audit-logs-title">操作审计</h2>
        <button className="session-button" type="button" disabled={state.status === 'loading'}
          onClick={() => void loadPage()}>
          {state.status === 'failed' || state.status === 'timedOut' ? '重试审计记录' : '刷新审计记录'}
        </button>
      </div>
      <div aria-busy={state.status === 'loading' || (state.status === 'ready' && state.more === 'loading')}>
        {state.status === 'loading' && <div className="empty-state"><p role="status">正在加载审计记录…</p></div>}
        {state.status === 'failed' && <div className="empty-state"><p role="alert">无法加载审计记录，请重试。</p></div>}
        {state.status === 'timedOut' && <div className="empty-state"><p role="alert">加载审计记录超时，请重试。</p></div>}
        {state.status === 'forbidden' && (
          <div className="empty-state"><p role="alert">当前企业的管理员权限已变化，无法查看审计记录。</p></div>
        )}
        {state.status === 'ready' && (state.items.length === 0
          ? <div className="empty-state"><p role="status">当前企业暂无审计记录。</p></div>
          : <AuditLogTable items={state.items} />)}
        {state.status === 'ready' && state.nextCursor !== null && (
          <div className="resource-pagination">
            {state.more === 'failed' && <p className="request-error" role="alert">下一页审计记录加载失败。</p>}
            {state.more === 'timedOut' && <p className="request-error" role="alert">加载下一页审计记录超时，请重试。</p>}
            <button className="session-button" type="button" disabled={state.more === 'loading'} onClick={() => {
              if (state.nextCursor !== null) void loadPage(state.nextCursor)
            }}>
              {state.more === 'loading' ? '正在加载更多…' : state.more === 'idle' ? '加载更多' : '重试加载更多'}
            </button>
          </div>
        )}
      </div>
    </section>
  )
}

function AuditLogTable({ items }: { items: AuditLogItem[] }) {
  return (
    <div className="resource-table-scroll" role="region" aria-label="审计记录列表" tabIndex={0}>
      <table className="resource-table">
        <thead>
          <tr>
            <th scope="col">操作时间（UTC）</th><th scope="col">操作者</th><th scope="col">操作</th>
            <th scope="col">对象</th><th scope="col">执行编号</th><th scope="col">结果</th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => (
            <tr key={item.auditLogId}>
              <td><time dateTime={item.occurredAt}>{item.occurredAt.replace('T', ' ').slice(0, -1)}</time></td>
              <td>
                {item.actorType === 'SYSTEM' ? '系统' : `用户 #${item.actorUserId}`}
                {item.action === 'SYNC_JOB_RETRIED' && item.requestedByUserId !== null
                  && <div>原任务发起人 #{item.requestedByUserId}</div>}
              </td>
              <td>{actionLabels.get(item.action) ?? '未知操作'}</td>
              <td>{targetLabels.get(item.targetType) ?? '对象'} #{item.targetId}</td>
              <td>{item.executionNumber ?? '—'}</td>
              <td>
                {item.outcome === 'SUCCEEDED' ? '成功' : '失败'}
                {item.reasonCode !== null && <div>{reasonLabels.get(item.reasonCode) ?? '暂无详细原因'}</div>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
