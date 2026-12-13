import { useLayoutEffect, useRef, useState } from 'react'
import { AuthApiError, readSyncJobs, retrySyncJob, WORKSPACE_REQUEST_TIMEOUT_MS } from './auth'
import type { SyncJob } from './auth'

type State = { status: 'loading' | 'failed' | 'forbidden' | 'timedOut' } | { status: 'ready'; jobs: SyncJob[] }
type Props = { tenantId: string; revision: number; canAdmin: boolean; onRefresh: () => void; onSessionExpired: () => void }

const statusLabels: Record<SyncJob['status'], string> = {
  PENDING: '等待执行', RUNNING: '执行中', SUCCEEDED: '成功', FAILED: '失败',
}
const failureLabels: Partial<Record<string, string>> = {
  REQUESTER_NOT_ADMIN: '发起人已无管理员权限',
  CLOUD_ACCOUNT_NOT_FOUND: '云账号不可用',
  CLOUD_READ_FAILED: '读取云资源失败',
  SYNC_EXECUTION_FAILED: '同步执行失败',
  SYNC_EXECUTION_INTERRUPTED: '执行中断或超过有效期',
}

function utcTime(value: string) {
  return <time dateTime={value}>{value.replace('T', ' ').replace(/(?:\.\d+)?Z$/, '')}</time>
}

export function SyncJobsPanel({ tenantId, revision, canAdmin, onRefresh, onSessionExpired }: Props) {
  const [state, setState] = useState<State>({ status: 'loading' })
  const [retrying, setRetrying] = useState<string>()
  const [feedback, setFeedback] = useState<{ message: string; error: boolean }>()
  const [retryDenied, setRetryDenied] = useState(false)
  const retryRequest = useRef<AbortController | null>(null)
  const showRetry = canAdmin && !retryDenied

  useLayoutEffect(() => () => retryRequest.current?.abort(), [])

  useLayoutEffect(() => {
    const request = new AbortController()
    const deadline = AbortSignal.timeout(WORKSPACE_REQUEST_TIMEOUT_MS)
    const signal = AbortSignal.any([request.signal, deadline])
    setState({ status: 'loading' })
    readSyncJobs(tenantId, signal)
      .then((jobs) => {
        signal.throwIfAborted()
        setState({ status: 'ready', jobs })
      })
      .catch((error: unknown) => {
        if (request.signal.aborted) return
        if (deadline.aborted) setState({ status: 'timedOut' })
        else if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
        else setState({ status: error instanceof AuthApiError && error.status === 403 ? 'forbidden' : 'failed' })
      })
    return () => request.abort()
  }, [tenantId, revision, onSessionExpired])

  async function retry(job: SyncJob) {
    if (!showRetry || !job.retryable || retryRequest.current !== null) return
    const request = new AbortController()
    const deadline = AbortSignal.timeout(WORKSPACE_REQUEST_TIMEOUT_MS)
    const signal = AbortSignal.any([request.signal, deadline])
    retryRequest.current = request
    setRetrying(job.syncJobId)
    setFeedback(undefined)
    try {
      await retrySyncJob(tenantId, job, signal)
      signal.throwIfAborted()
      setFeedback({ message: '同步任务已重新排队。', error: false })
      onRefresh()
    } catch (error) {
      if (request.signal.aborted) return
      if (!deadline.aborted && error instanceof AuthApiError && error.status === 401) {
        onSessionExpired()
        return
      }
      if (!deadline.aborted && error instanceof AuthApiError && error.code === 'TENANT_ADMIN_REQUIRED') {
        setRetryDenied(true)
        setFeedback({ message: '你没有重试此任务的管理员权限。', error: true })
      } else {
        const message = deadline.aborted ? '重试请求超时，结果未确认。请查看刷新后的任务状态。'
          : error instanceof AuthApiError && (error.status === 404 || error.status === 409)
            ? '任务状态已变化，请查看刷新后的列表。'
            : '无法确认是否已重新排队，请查看刷新后的任务状态。'
        setFeedback({ message, error: true })
        // Hide stale retry controls until a fresh execution number has been read.
        setState({ status: 'loading' })
        onRefresh()
      }
    } finally {
      retryRequest.current = null
      if (!request.signal.aborted) setRetrying(undefined)
    }
  }

  return (
    <section className="resource-panel" aria-labelledby="sync-jobs-title">
      <div className="resource-heading">
        <h2 id="sync-jobs-title">近期同步任务</h2>
        <button className="session-button" type="button" disabled={state.status === 'loading'} onClick={onRefresh}>
          刷新任务与资源
        </button>
      </div>
      {feedback && <div className="resource-pagination"><p role={feedback.error ? 'alert' : 'status'}>{feedback.message}</p></div>}
      {state.status === 'loading' && <div className="empty-state"><p role="status">正在加载同步任务…</p></div>}
      {state.status === 'timedOut' && <div className="empty-state"><p role="alert">加载同步任务超时，请刷新重试。</p></div>}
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
              <th scope="col">执行次数</th><th scope="col">读取数</th>
              <th scope="col">提交时间（UTC）</th><th scope="col">完成时间（UTC）</th>
              {showRetry && <th scope="col">操作</th>}
            </tr></thead>
            <tbody>
              {state.jobs.map((job) => (
                <tr key={job.syncJobId}>
                  <td>{job.syncJobId}</td><td>{job.cloudAccountId}</td>
                  <td>{statusLabels[job.status]}{job.failureCode && <div>{failureLabels[job.failureCode] ?? '同步执行失败'}</div>}</td>
                  <td>{job.executionNumber}</td>
                  <td>{job.resourceCount ?? '—'}</td><td>{utcTime(job.createdAt)}</td>
                  <td>{job.finishedAt === null ? '—' : utcTime(job.finishedAt)}</td>
                  {showRetry && <td>{job.retryable && (
                    <button className="session-button" type="button" disabled={retrying !== undefined} onClick={() => void retry(job)}>
                      {retrying === job.syncJobId ? '重新排队中…' : '重试任务'}
                    </button>
                  )}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>)}
    </section>
  )
}
