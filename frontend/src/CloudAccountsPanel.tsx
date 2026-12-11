import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthApiError, readCloudAccounts, registerCloudAccount, submitSyncJob } from './auth'
import type { CloudAccount } from './auth'

type ListState = { status: 'loading' | 'failed' | 'forbidden' }
  | { status: 'ready'; items: CloudAccount[]; nextCursor: string | null; more: 'idle' | 'loading' | 'failed' }
type Registration = { status: 'idle' | 'sending' | 'registered' | 'denied' }
  | { status: 'invalid' | 'failed'; message: string }
type SyncSubmission = { status: 'sending' | 'submitted' } | { status: 'retry'; key: string; message: string }

type Props = { tenantId: string; canRegister: boolean; onSessionExpired: () => void; onAccountRegistered: () => void }

const SYNC_SUBMISSION_TIMEOUT_MS = 10_000

export function CloudAccountsPanel({ tenantId, canRegister, onSessionExpired, onAccountRegistered }: Props) {
  const [list, setList] = useState<ListState>({ status: 'loading' })
  const [registration, setRegistration] = useState<Registration>({ status: 'idle' })
  const [submissions, setSubmissions] = useState<Partial<Record<string, SyncSubmission>>>({})
  const listRequest = useRef<AbortController | null>(null)
  const registrationRequest = useRef<AbortController | null>(null)
  const syncRequests = useRef(new Map<string, AbortController>())

  useLayoutEffect(() => () => {
    listRequest.current?.abort()
    registrationRequest.current?.abort()
    syncRequests.current.forEach((request) => request.abort())
    syncRequests.current.clear()
  }, [])

  const loadPage = useCallback(async (beforeId?: string) => {
    const firstPage = beforeId === undefined
    if (!firstPage && listRequest.current) return

    listRequest.current?.abort()
    const request = new AbortController()
    listRequest.current = request
    if (firstPage) setList({ status: 'loading' })
    else setList((current) => current.status === 'ready' ? { ...current, more: 'loading' } : current)

    try {
      const page = await readCloudAccounts(tenantId, beforeId, request.signal)
      if (request.signal.aborted) return
      setList((current) => ({
        status: 'ready',
        items: !firstPage && current.status === 'ready' ? [...current.items, ...page.items] : page.items,
        nextCursor: page.nextCursor,
        more: 'idle',
      }))
    } catch (error) {
      if (request.signal.aborted) return
      if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
      else if (error instanceof AuthApiError && error.status === 403) setList({ status: 'forbidden' })
      else if (firstPage) setList({ status: 'failed' })
      else setList((current) => current.status === 'ready' ? { ...current, more: 'failed' } : current)
    } finally {
      if (listRequest.current === request) listRequest.current = null
    }
  }, [tenantId, onSessionExpired])

  useEffect(() => {
    void loadPage()
  }, [loadPage])

  const registered = registration.status === 'registered'
  const submitting = registration.status === 'sending'
  const canShowForm = canRegister && registration.status !== 'denied' && list.status !== 'forbidden'
  const canSync = canRegister && list.status !== 'forbidden'
  const awaitingRefresh = registered && list.status !== 'ready'

  async function handleRegister(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!canShowForm || awaitingRefresh || registrationRequest.current) return

    const form = event.currentTarget
    const fields = new FormData(form)
    const externalAccountId = trimField(fields.get('externalAccountId'))
    const displayName = trimField(fields.get('displayName'))
    if (!/^[A-Za-z0-9._-]{1,128}$/.test(externalAccountId)) {
      setRegistration({ status: 'invalid', message: '外部账号 ID 须为 1–128 个英文字母、数字、点、下划线或连字符。' })
      return
    }
    if (!displayName || [...displayName].length > 128) {
      setRegistration({ status: 'invalid', message: '显示名须为 1–128 个字符。' })
      return
    }

    const request = new AbortController()
    registrationRequest.current = request
    setRegistration({ status: 'sending' })
    try {
      await registerCloudAccount(tenantId, { externalAccountId, displayName }, request.signal)
      if (request.signal.aborted) return
      form.reset()
      setRegistration({ status: 'registered' })
      onAccountRegistered()
      void loadPage()
    } catch (error) {
      if (request.signal.aborted) return
      if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
      else if (error instanceof AuthApiError && error.code === 'TENANT_ADMIN_REQUIRED') setRegistration({ status: 'denied' })
      else setRegistration({ status: 'failed', message: registerError(error) })
    } finally {
      registrationRequest.current = null
    }
  }

  async function handleSync(cloudAccountId: string) {
    if (!canSync || syncRequests.current.has(cloudAccountId)) return

    const previous = submissions[cloudAccountId]
    const key = previous?.status === 'retry' ? previous.key : crypto.randomUUID()
    const request = new AbortController()
    syncRequests.current.set(cloudAccountId, request)
    const deadline = window.setTimeout(() => request.abort(), SYNC_SUBMISSION_TIMEOUT_MS)
    setSubmissions((current) => ({ ...current, [cloudAccountId]: { status: 'sending' } }))
    try {
      await submitSyncJob(tenantId, cloudAccountId, key, request.signal)
      if (!request.signal.aborted) {
        setSubmissions((current) => ({ ...current, [cloudAccountId]: { status: 'submitted' } }))
      }
    } catch (error) {
      if (syncRequests.current.get(cloudAccountId) !== request) return
      if (!request.signal.aborted && error instanceof AuthApiError && error.status === 401) {
        onSessionExpired()
        return
      }
      const message = request.signal.aborted
        ? '等待同步提交响应超时，暂时无法确认结果，请重试。' : syncSubmissionError(error)
      setSubmissions((current) => ({ ...current, [cloudAccountId]: { status: 'retry', key, message } }))
    } finally {
      window.clearTimeout(deadline)
      if (syncRequests.current.get(cloudAccountId) === request) syncRequests.current.delete(cloudAccountId)
    }
  }

  return (
    <section className="cloud-account-panel" aria-labelledby="cloud-account-title">
      <div className="resource-heading"><h2 id="cloud-account-title">云账号</h2></div>
      {canShowForm && (
        <form className="cloud-account-form" method="post" onSubmit={handleRegister} noValidate aria-busy={submitting}>
          <fieldset disabled={submitting || awaitingRefresh}>
            <div className="cloud-account-field">
              <label htmlFor="external-account-id">外部账号 ID</label>
              <input id="external-account-id" name="externalAccountId" required autoCapitalize="off" spellCheck={false} />
            </div>
            <div className="cloud-account-field">
              <label htmlFor="cloud-account-display-name">账号显示名</label>
              <input id="cloud-account-display-name" name="displayName" required />
            </div>
            <button className="session-button" type="submit">{submitting ? '登记中…' : '登记云账号'}</button>
          </fieldset>
        </form>
      )}
      <div className="cloud-account-list" aria-busy={list.status === 'loading' || (list.status === 'ready' && list.more === 'loading')}>
        {(registration.status === 'invalid' || registration.status === 'failed') && (
          <p className="request-error" role="alert">{registration.message}</p>
        )}
        {registration.status === 'denied' && <p className="request-error" role="alert">你没有当前企业的云账号登记权限。</p>}
        {registered && list.status === 'ready' && <p className="member-success" role="status">云账号已登记。</p>}
        {list.status === 'loading' && <p role="status">{registered ? '账号已登记，正在刷新列表…' : '正在加载云账号…'}</p>}
        {list.status === 'forbidden' && (
          <p role="alert">{registered ? '账号已登记，当前无权读取该企业的云账号。' : '你无权读取该企业的云账号。'}</p>
        )}
        {list.status === 'failed' && (
          <>
            <p role="alert">{registered ? '账号已登记，列表刷新失败。' : '无法加载云账号列表。'}</p>
            <button className="session-button" type="button" onClick={() => void loadPage()}>重试刷新账号列表</button>
          </>
        )}
        {list.status === 'ready' && (
          <>
            {list.items.length === 0 ? <p role="status">当前企业暂无云账号。</p> : (
              <table>
                <thead><tr>
                  <th scope="col">显示名</th><th scope="col">厂商</th><th scope="col">外部账号 ID</th>
                  {canSync && <th scope="col">同步</th>}
                </tr></thead>
                <tbody>
                  {list.items.map((account) => {
                    const submission = submissions[account.cloudAccountId]
                    return (
                      <tr key={account.cloudAccountId}>
                        <td>{account.displayName}</td><td>{account.provider}</td><td>{account.externalAccountId}</td>
                        {canSync && <td className="cloud-account-sync">
                          <button className="session-button" type="button" disabled={submission?.status === 'sending'}
                            onClick={() => void handleSync(account.cloudAccountId)}>
                            {submission?.status === 'sending' ? '提交中…'
                              : submission?.status === 'retry' ? '重试提交' : '发起同步'}
                          </button>
                          {submission?.status === 'submitted' && <p className="member-success" role="status">
                            同步任务已提交，等待执行
                          </p>}
                          {submission?.status === 'retry' && <p className="request-error" role="alert">{submission.message}</p>}
                        </td>}
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            )}
            {list.more === 'failed' && <p role="alert">下一页加载失败。</p>}
            {list.nextCursor !== null && (
              <button className="session-button" type="button" disabled={list.more === 'loading'}
                onClick={() => {
                  if (list.nextCursor !== null) void loadPage(list.nextCursor)
                }}>
                {list.more === 'loading' ? '正在加载…' : list.more === 'failed' ? '重试加载更多' : '加载更多'}
              </button>
            )}
          </>
        )}
      </div>
    </section>
  )
}

function trimField(value: FormDataEntryValue | null) {
  return String(value ?? '').replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '')
}

function registerError(error: unknown) {
  if (error instanceof AuthApiError) {
    if (error.code === 'INVALID_CLOUD_ACCOUNT_INPUT') return '请核对外部账号 ID 和显示名的格式及长度。'
    if (error.status === 409) return '该外部账号 ID 已在当前企业登记。'
    if (error.code === 'CSRF_INVALID') return '提交的安全校验未通过，请重试。'
    if (error.status === 403) return '你没有当前企业的云账号登记权限。'
  }
  return '暂时无法确认登记结果，请核对账号列表后再试。'
}

function syncSubmissionError(error: unknown) {
  if (error instanceof AuthApiError) {
    if (error.code === 'CSRF_INVALID') return '请求的安全校验未通过，请重试。'
    if (error.status === 403) return '你没有发起同步的权限。'
    if (error.status === 404) return '云账号不存在。'
  }
  return '暂时无法确认同步任务是否已提交，请重试。'
}
