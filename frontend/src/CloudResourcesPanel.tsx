import { Cloud } from 'lucide-react'
import { useCallback, useLayoutEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthApiError, readCloudAccounts, readCloudResources } from './auth'
import type { CloudAccount, CloudResource, CloudResourceFilters } from './auth'

type ListState = { status: 'loading' } | { status: 'failed'; message: string }
  | { status: 'ready'; items: CloudResource[]; nextCursor: string | null; more: 'idle' | 'loading' | 'failed' }
type Props = { tenantId: string; onSessionExpired: () => void }
type FilterDraft = { cloudAccountId: string; region: string; status: CloudResource['status'] | '' }
type AccountOptions = { status: 'loading' | 'ready' | 'failed'; items: CloudAccount[] }

const emptyDraft: FilterDraft = { cloudAccountId: '', region: '', status: '' }
const regionPattern = /^[a-z0-9]+(?:-[a-z0-9]+)*$/

const utcTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'UTC', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})

export function CloudResourcesPanel({ tenantId, onSessionExpired, accountRevision, refreshRevision }:
  Props & { accountRevision: number; refreshRevision: number }) {
  const [draft, setDraft] = useState<FilterDraft>(emptyDraft)
  const [regionInvalid, setRegionInvalid] = useState(false)
  const [query, setQuery] = useState<{ version: number; filters: CloudResourceFilters }>({ version: 0, filters: {} })
  const [accounts, setAccounts] = useState<AccountOptions>({ status: 'loading', items: [] })
  const [accountAttempt, setAccountAttempt] = useState(0)

  useLayoutEffect(() => {
    const request = new AbortController()
    setAccounts((current) => ({ ...current, status: 'loading' }))
    async function loadAccounts() {
      const items: CloudAccount[] = []
      const visitedCursors = new Set<string>()
      let cursor: string | null = null
      try {
        do {
          const page = await readCloudAccounts(tenantId, cursor ?? undefined, request.signal)
          if (request.signal.aborted) return
          if (page.items.some((account) => account?.tenantId !== tenantId || typeof account.cloudAccountId !== 'string')) {
            throw new Error('Unexpected cloud account scope or identifier')
          }
          items.push(...page.items)
          cursor = page.nextCursor
          if (cursor !== null) {
            if (visitedCursors.has(cursor)) throw new Error('Repeated cloud account cursor')
            visitedCursors.add(cursor)
          }
        } while (cursor !== null)
        setAccounts({ status: 'ready', items })
      } catch (error) {
        if (request.signal.aborted) return
        if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else setAccounts((current) => ({ ...current, status: 'failed' }))
      }
    }
    void loadAccounts()
    return () => request.abort()
  }, [tenantId, accountRevision, accountAttempt, onSessionExpired])

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (draft.region !== '' && (draft.region.length > 64 || !regionPattern.test(draft.region))) {
      setRegionInvalid(true)
      return
    }
    const filters = {
      cloudAccountId: draft.cloudAccountId || undefined,
      region: draft.region || undefined,
      status: draft.status || undefined,
    }
    setQuery((current) => ({ version: current.version + 1, filters }))
  }

  function clearFilters() {
    setDraft(emptyDraft)
    setRegionInvalid(false)
    setQuery((current) => ({ version: current.version + 1, filters: {} }))
  }

  return (
    <section className="resource-panel" aria-labelledby="tenant-resource-title">
      <div className="resource-heading"><h2 id="tenant-resource-title">资源清单</h2></div>
      <form className="resource-filter-form" onSubmit={applyFilters}>
        <div className="resource-filter-fields">
          <div className="resource-filter-field">
            <label htmlFor="resource-filter-account">归属账号</label>
            <select id="resource-filter-account" value={draft.cloudAccountId} disabled={accounts.status !== 'ready' && accounts.items.length === 0}
              onChange={(event) => setDraft({ ...draft, cloudAccountId: event.target.value })}>
              <option value="">全部账号</option>
              {accounts.items.map((account) => (
                <option key={account.cloudAccountId} value={account.cloudAccountId}>
                  {account.displayName} · {account.externalAccountId}
                </option>
              ))}
            </select>
          </div>
          <div className="resource-filter-field">
            <label htmlFor="resource-filter-region">地区</label>
            <input id="resource-filter-region" value={draft.region} placeholder="例如 mock-cn-north"
              aria-invalid={regionInvalid || undefined} aria-describedby={regionInvalid ? 'resource-region-error' : undefined}
              autoCapitalize="off" spellCheck={false} onChange={(event) => {
                setDraft({ ...draft, region: event.target.value })
                setRegionInvalid(false)
              }} />
          </div>
          <div className="resource-filter-field">
            <label htmlFor="resource-filter-status">状态</label>
            <select id="resource-filter-status" value={draft.status}
              onChange={(event) => setDraft({ ...draft, status: event.target.value as FilterDraft['status'] })}>
              <option value="">全部状态</option>
              <option value="RUNNING">RUNNING</option>
              <option value="STOPPED">STOPPED</option>
              <option value="UNKNOWN">UNKNOWN</option>
            </select>
          </div>
        </div>
        {regionInvalid && <p id="resource-region-error" className="request-error" role="alert">
          地区须为 1–64 个小写英文字母或数字，分段使用单个连字符。
        </p>}
        {accounts.status === 'loading' && <p className="resource-filter-status" role="status">正在加载账号选项…</p>}
        {accounts.status === 'failed' && <div className="resource-filter-actions">
          <p className="request-error" role="alert">无法加载账号选项。</p>
          <button className="session-button" type="button" onClick={() => setAccountAttempt((value) => value + 1)}>重试账号选项</button>
        </div>}
        <div className="resource-filter-actions">
          <button className="session-button" type="submit">应用筛选</button>
          <button className="session-button" type="button" onClick={clearFilters}>清空筛选</button>
        </div>
      </form>
      <CloudResourceList key={`${query.version}:${refreshRevision}`} tenantId={tenantId}
        filters={query.filters} onSessionExpired={onSessionExpired} />
    </section>
  )
}

function CloudResourceList({ tenantId, filters, onSessionExpired }: Props & { filters: CloudResourceFilters }) {
  const [state, setState] = useState<ListState>({ status: 'loading' })
  const activeRequest = useRef<AbortController | null>(null)

  const loadPage = useCallback(async (beforeId?: string) => {
    if (activeRequest.current !== null) return
    const request = new AbortController()
    activeRequest.current = request
    const firstPage = beforeId === undefined
    if (firstPage) setState({ status: 'loading' })
    else setState((current) => current.status === 'ready' ? { ...current, more: 'loading' } : current)

    try {
      const page = await readCloudResources(tenantId, { ...filters, beforeId }, request.signal)
      if (request.signal.aborted) return
      setState((current) => ({
        status: 'ready', items: !firstPage && current.status === 'ready' ? [...current.items, ...page.items] : page.items,
        nextCursor: page.nextCursor, more: 'idle',
      }))
    } catch (error) {
      if (request.signal.aborted) return
      if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
      else if (!firstPage) setState((current) => current.status === 'ready' ? { ...current, more: 'failed' } : current)
      else {
        const message = error instanceof AuthApiError && error.status === 403
          ? '你无权读取该企业的资源。' : '无法加载资源清单。'
        setState({ status: 'failed', message })
      }
    } finally {
      if (activeRequest.current === request) activeRequest.current = null
    }
  }, [filters, onSessionExpired, tenantId])

  useLayoutEffect(() => {
    void loadPage()
    return () => {
      activeRequest.current?.abort()
      activeRequest.current = null
    }
  }, [loadPage])

  return (
    <div aria-busy={state.status === 'loading' || (state.status === 'ready' && state.more === 'loading')}>
      {state.status === 'loading' && <div className="empty-state"><p role="status">正在加载资源清单…</p></div>}
      {state.status === 'failed' && (
        <div className="empty-state">
          <p role="alert">{state.message}</p>
          <button className="session-button" type="button" onClick={() => void loadPage()}>重试资源清单</button>
        </div>
      )}
      {state.status === 'ready' && (state.items.length === 0 ? (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true"><Cloud size={30} strokeWidth={1.7} /></span>
          <p role="status">{Object.values(filters).some(Boolean) ? '没有符合筛选条件的资源。' : '当前企业暂无云资源。'}</p>
        </div>
      ) : (
        <div className="resource-table-scroll" role="region" aria-label="资源列表" tabIndex={0}>
          <table className="resource-table">
            <thead>
              <tr>
                <th scope="col">主机名</th><th scope="col">实例标识</th><th scope="col">归属账号</th>
                <th scope="col">地区</th><th scope="col">状态</th><th scope="col">最近发现时间（UTC）</th>
              </tr>
            </thead>
            <tbody>
              {state.items.map((resource) => (
                <tr key={resource.resourceId}>
                  <td>{resource.displayName}</td><td>{resource.externalResourceId}</td>
                  <td>{resource.accountDisplayName}</td><td>{resource.region}</td><td>{resource.status}</td>
                  <td><time dateTime={resource.lastSeenAt}>{utcTime.format(new Date(resource.lastSeenAt))}</time></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
      {state.status === 'ready' && state.nextCursor !== null && (
        <div className="resource-pagination">
          {state.more === 'failed' && <p className="request-error" role="alert">下一页加载失败。</p>}
          <button className="session-button" type="button" disabled={state.more === 'loading'} onClick={() => {
            if (state.nextCursor !== null) void loadPage(state.nextCursor)
          }}>
            {state.more === 'loading' ? '正在加载更多…' : state.more === 'failed' ? '重试加载更多' : '加载更多'}
          </button>
        </div>
      )}
    </div>
  )
}
