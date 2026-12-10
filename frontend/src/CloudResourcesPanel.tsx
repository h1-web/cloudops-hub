import { Cloud } from 'lucide-react'
import { useLayoutEffect, useState } from 'react'
import { AuthApiError, readCloudResources } from './auth'
import type { CloudResource } from './auth'

type ListState = { status: 'loading' } | { status: 'failed'; message: string }
  | { status: 'ready'; items: CloudResource[] }
type Props = { tenantId: string; onSessionExpired: () => void }

const utcTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'UTC', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})

export function CloudResourcesPanel({ tenantId, onSessionExpired }: Props) {
  const [state, setState] = useState<ListState>({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)

  useLayoutEffect(() => {
    const request = new AbortController()
    readCloudResources(tenantId, request.signal).then(
      (items) => {
        if (!request.signal.aborted) setState({ status: 'ready', items })
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else {
          const message = error instanceof AuthApiError && error.status === 403
            ? '你无权读取该企业的资源。' : '无法加载资源清单。'
          setState({ status: 'failed', message })
        }
      },
    )
    return () => request.abort()
  }, [tenantId, onSessionExpired, attempt])

  return (
    <section className="resource-panel" aria-labelledby="tenant-resource-title" aria-busy={state.status === 'loading'}>
      <div className="resource-heading"><h2 id="tenant-resource-title">资源清单</h2></div>
      {state.status === 'loading' && <div className="empty-state"><p role="status">正在加载资源清单…</p></div>}
      {state.status === 'failed' && (
        <div className="empty-state">
          <p role="alert">{state.message}</p>
          <button className="session-button" type="button" onClick={() => {
            setState({ status: 'loading' })
            setAttempt((value) => value + 1)
          }}>重试资源清单</button>
        </div>
      )}
      {state.status === 'ready' && (state.items.length === 0 ? (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true"><Cloud size={30} strokeWidth={1.7} /></span>
          <p role="status">当前企业暂无云资源。</p>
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
    </section>
  )
}
