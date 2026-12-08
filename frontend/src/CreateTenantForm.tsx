import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthApiError, createTenant } from './auth'

type FormError = { message: string; field?: 'code' | 'displayName' }

type CreateTenantFormProps = {
  awaitingList: boolean
  onCreated: (tenantId: string) => void
  onSessionExpired: () => void
}

export function CreateTenantForm({ awaitingList, onCreated, onSessionExpired }: CreateTenantFormProps) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<FormError>()
  const submission = useRef<AbortController | null>(null)

  useEffect(() => () => submission.current?.abort(), [])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submission.current || awaitingList) return

    const form = event.currentTarget
    const fields = new FormData(form)
    const code = trimField(fields.get('code'))
    const displayName = trimField(fields.get('displayName'))
    if (code.length > 64 || !/^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/.test(code)) {
      setError({ field: 'code', message: '企业编码须为 1–64 个英文字母或数字，可用单个连字符分隔。' })
      return
    }
    if (!displayName || [...displayName].length > 128) {
      setError({ field: 'displayName', message: '显示名须为 1–128 个字符。' })
      return
    }

    const request = new AbortController()
    submission.current = request
    setError(undefined)
    setPending(true)
    try {
      const created = await createTenant({ code, displayName }, request.signal)
      if (request.signal.aborted) return
      form.reset()
      onCreated(created.tenantId)
    } catch (failure) {
      if (request.signal.aborted) return
      if (failure instanceof AuthApiError && failure.status === 401) {
        onSessionExpired()
        return
      }
      setError(creationError(failure))
    } finally {
      submission.current = null
      if (!request.signal.aborted) setPending(false)
    }
  }

  return (
    <section className="resource-panel tenant-create-panel" aria-labelledby="tenant-create-title">
      <div className="resource-heading">
        <h2 id="tenant-create-title">创建企业</h2>
      </div>
      <form className="tenant-create-form" method="post" onSubmit={handleSubmit} noValidate aria-busy={pending}>
        <fieldset disabled={pending || awaitingList}>
          <div className="tenant-create-field">
            <label htmlFor="tenant-code">企业编码</label>
            <input id="tenant-code" name="code" required spellCheck={false} autoCapitalize="off" placeholder="company-a"
              aria-invalid={error?.field === 'code'} aria-describedby={error?.field === 'code' ? 'tenant-create-error' : undefined} />
          </div>
          <div className="tenant-create-field">
            <label htmlFor="tenant-display-name">显示名</label>
            <input id="tenant-display-name" name="displayName" required
              aria-invalid={error?.field === 'displayName'} aria-describedby={error?.field === 'displayName' ? 'tenant-create-error' : undefined} />
          </div>
          <button className="session-button" type="submit">{pending ? '创建中…' : '创建企业'}</button>
        </fieldset>
        {error && <p id="tenant-create-error" className="request-error" role="alert">{error.message}</p>}
      </form>
    </section>
  )
}

function trimField(value: FormDataEntryValue | null) {
  return String(value ?? '').replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '')
}

function creationError(error: unknown): FormError {
  if (error instanceof AuthApiError) {
    switch (error.code) {
      case 'TENANT_CODE_CONFLICT':
        return { field: 'code', message: '该企业编码已被使用，请换一个编码。' }
      case 'INVALID_TENANT_INPUT':
        return { message: '请检查企业编码和显示名的格式及长度。' }
      case 'CSRF_INVALID':
        return { message: '提交的安全校验未通过，请重试。' }
    }
  }
  return { message: '暂时无法确认创建结果，请核对所属企业后再试。' }
}
