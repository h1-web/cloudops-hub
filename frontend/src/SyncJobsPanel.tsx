import { useLayoutEffect, useState } from 'react'
import { AuthApiError, readSyncJobs } from './auth'
import type { SyncJob } from './auth'

type State = { status: 'loading' | 'failed' | 'forbidden' } | { status: 'ready'; jobs: SyncJob[] }
type Props = { tenantId: string; revision: number; onRefresh: () => void; onSessionExpired: () => void }

const statusLabels: Record<SyncJob['status'], string> = {
  PENDING: '等待执行', RUNNING: '执行中', SUCCEEDED: '成功', FAILED: '失败',
}
const failureLabels: Partial<Record<string, string>> = {
  REQUESTER_NOT_ADMIN: '发起人已无管理员权限',
  CLOUD_ACCOUNT_NOT_FOUND: '云账号不可用',
  CLOUD_READ_FAILED: '读取云资源失败',
  SYNC_EXECUTION_FAILED: '同步执行失败',
}

function utcTime(value: string) {
  return <time dateTime={value}>{value.replace('T', ' ').replace(/(?:\.\d+)?Z$/, '')}</time>
}

export function SyncJobsPanel({ tenantId, revision, onRefresh, onSessionExpired }: Props) {
  const [state, setState] = useState<State>({ status: 'loading' })

  useLayoutEffect(() => {
    const request = new AbortController()
    setState({ status: 'loading' })
    readSyncJobs(tenantId, request.signal).then(
      (jobs) => {
        if (!request.signal.aborted) setState({ status: 'ready', jobs })
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else setState({ status: error instanceof AuthApiError && error.status === 403 ? 'forbidden' : 'failed' })
      },
    )
    return () => request.abort()
  }, [tenantId, revision, onSessionExpired])

  return (
    <section className="resource-panel" aria-labelledby="sync-jobs-title">
      <div className="resource-heading">
        <h2 id="sync-jobs-title">近期同步任务</h2>
        <button className="session-button" type="button" disabled={state.status === 'loading'} onClick={onRefresh}>
          刷新任务与资源
        </button>
      </div>
      {state.status === 'loading' && <div className="empty-state"><p role="status">正在加载同步任务…</p></div>}
      {(state.status === 'failed' || state.status === 'forbidden') && (
        <div className="empty-state">
          <p role="alert">{state.status === 'failed' ? '无法加载同步任务，请刷新重试。' : '你无权读取该企业的同步任务。'}</p>
        </div>
      )}
      {state.status === 'ready' && (state.jobs.length === 0
        ? <div className="empty-state"><p role="status">当前企业暂无同步任务。</p></div>
        : <div className="resource-table-scroll" role="region" aria-label="同步任务列表" tabIndex={0}>
          <table className="resource-table">
            <thead><tr>
              <th scope="col">任务 ID</th><th scope="col">云账号 ID</th><th scope="col">状态</th>
              <th scope="col">读取数</th><th scope="col">提交时间（UTC）</th><th scope="col">完成时间（UTC）</th>
            </tr></thead>
            <tbody>
              {state.jobs.map((job) => (
                <tr key={job.syncJobId}>
                  <td>{job.syncJobId}</td><td>{job.cloudAccountId}</td>
                  <td>{statusLabels[job.status]}{job.failureCode && <div>{failureLabels[job.failureCode] ?? '同步执行失败'}</div>}</td>
                  <td>{job.resourceCount ?? '—'}</td><td>{utcTime(job.createdAt)}</td>
                  <td>{job.finishedAt === null ? '—' : utcTime(job.finishedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>)}
    </section>
  )
}
