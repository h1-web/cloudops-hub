import { useLayoutEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { addTenantMember, AuthApiError } from './auth'

type Feedback = { kind: 'success'; username: string; role: 'MEMBER' } | { kind: 'error'; message: string }

type Props = { tenantId: string; onSessionExpired: () => void; onAdminDenied: () => void }

export function AddTenantMemberForm({ tenantId, onSessionExpired, onAdminDenied }: Props) {
  const [feedback, setFeedback] = useState<Feedback>()
  const [pending, setPending] = useState(false)
  const submission = useRef<AbortController | null>(null)

  useLayoutEffect(() => () => submission.current?.abort(), [])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submission.current) return

    const form = event.currentTarget
    const username = String(new FormData(form).get('username') ?? '').replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '')
    if (!username) {
      setFeedback({ kind: 'error', message: '请输入已有平台用户名。' })
      return
    }

    const request = new AbortController()
    submission.current = request
    setPending(true)
    setFeedback(undefined)

    try {
      const member = await addTenantMember(tenantId, username, request.signal)
      if (request.signal.aborted) return
      form.reset()
      setFeedback({ kind: 'success', username: member.username, role: member.role })
    } catch (error) {
      if (request.signal.aborted) return
      if (error instanceof AuthApiError && error.status === 401) onSessionExpired()
      else if (error instanceof AuthApiError && error.status === 403 && error.code !== 'CSRF_INVALID') onAdminDenied()
      else setFeedback({ kind: 'error', message: memberError(error) })
    } finally {
      submission.current = null
      if (!request.signal.aborted) setPending(false)
    }
  }

  return (
    <section className="member-panel" aria-labelledby="member-add-title">
      <h2 id="member-add-title">添加成员</h2>
      <form method="post" onSubmit={handleSubmit} noValidate aria-busy={pending}>
        <fieldset disabled={pending}>
          <div className="member-field">
            <label htmlFor="member-username">已有平台用户名</label>
            <input id="member-username" name="username" required spellCheck={false} autoCapitalize="off" />
          </div>
          <button className="session-button" type="submit">{pending ? '添加中…' : '添加成员'}</button>
        </fieldset>
      </form>
      {feedback?.kind === 'error' && <p className="request-error" role="alert">{feedback.message}</p>}
      {feedback?.kind === 'success' && <p className="member-success" role="status">
        已添加 <strong>{feedback.username}</strong>，角色为 <span className="role-badge">{feedback.role}</span>。
      </p>}
    </section>
  )
}

function memberError(error: unknown) {
  if (error instanceof AuthApiError) {
    switch (error.code) {
      case 'PLATFORM_USER_NOT_FOUND': return '该平台用户不存在，请核对用户名。'
      case 'TENANT_MEMBER_ALREADY_EXISTS': return '该用户已是当前企业的成员。'
      case 'INVALID_TENANT_MEMBER_INPUT': return '请输入有效的平台用户名，最多 64 个字符。'
      case 'CSRF_INVALID': return '提交的安全校验未通过，请重试。'
    }
  }
  return '暂时无法确认添加结果，请核对成员后再试。'
}
