import { ArrowLeft, ArrowUpRight, Building2, Cloud, Database, Info, Layers3, LockKeyhole, LogOut, ShieldCheck, UserRound } from 'lucide-react'
import { useEffect, useRef, useState, useSyncExternalStore } from 'react'
import type { FormEvent } from 'react'
import { AuthApiError, readSession, signIn, signOut } from './auth'
import type { CurrentUser } from './auth'

const companies = {
  a: { name: '甲公司', role: 'ADMIN', roleName: '管理员' },
  b: { name: '乙公司', role: 'MEMBER', roleName: '普通成员' },
} as const

type Company = keyof typeof companies

type SessionState = { status: 'loading' | 'unavailable' | 'signedOut' }
  | { status: 'signedIn'; user: CurrentUser }

function subscribeToHash(onChange: () => void) {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

function isPreviewPage() {
  return window.location.hash === '#preview'
}

function Brand() {
  return (
    <span className="brand">
      <span className="brand-mark" aria-hidden="true"><Layers3 size={21} strokeWidth={2.25} /></span>
      <span>CloudOps <strong>Hub</strong></span>
    </span>
  )
}

function LoginPage({ onSignIn }: { onSignIn: (user: CurrentUser) => void }) {
  const [pending, setPending] = useState(false)
  const [failure, setFailure] = useState<'credentials' | 'retry' | null>(null)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (pending) return

    const fields = new FormData(event.currentTarget)
    setPending(true)
    setFailure(null)
    try {
      onSignIn(await signIn(String(fields.get('username') ?? ''), String(fields.get('password') ?? '')))
    } catch (error) {
      setFailure(error instanceof AuthApiError && error.code === 'INVALID_CREDENTIALS' ? 'credentials' : 'retry')
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="login-card">
      <section className="login-content" aria-labelledby="login-title">
        <span className="login-icon" aria-hidden="true"><LockKeyhole size={25} /></span>
        <h1 id="login-title" tabIndex={-1}>登录控制台</h1>
        <p className="intro">使用企业账号访问你的云资源工作台。</p>
        <form method="post" onSubmit={handleSubmit} aria-describedby={failure ? 'login-status' : undefined} aria-busy={pending}>
          <fieldset disabled={pending}>
            <label htmlFor="username">企业用户名</label>
            <div className="input-wrap">
              <UserRound size={17} aria-hidden="true" />
              <input id="username" name="username" type="text" autoComplete="username" placeholder="企业用户名" required />
            </div>
            <label htmlFor="password">密码</label>
            <div className="input-wrap">
              <LockKeyhole size={17} aria-hidden="true" />
              <input id="password" name="password" type="password" autoComplete="current-password" placeholder="账号密码" required />
            </div>
            <button className="login-submit" type="submit">{pending ? '登录中…' : failure === 'retry' ? '重试登录' : '登录'}</button>
          </fieldset>
        </form>
        {failure && <p id="login-status" className="request-error" role="alert">
          <Info size={16} aria-hidden="true" />
          {failure === 'credentials' ? '用户名或密码无效，请核对后重试。' : '暂时无法完成登录，请检查后端服务后重试。'}
        </p>}
        <a className="preview-link" href="#preview">打开工作台预览 <ArrowUpRight size={18} aria-hidden="true" /></a>
      </section>
      <aside className="login-art" aria-label="云资源工作台">
        <div className="cloud-scene" aria-hidden="true">
          <div className="orbit orbit-wide" />
          <div className="orbit orbit-mid" />
          <div className="orbit orbit-inner" />
          <span className="orbit-light light-one" />
          <span className="orbit-light light-two" />
          <span className="orbit-light light-three" />
          <div className="scene-device device-shield"><ShieldCheck size={25} /></div>
          <div className="scene-device device-data"><Database size={24} /></div>
          <div className="scene-device device-cloud"><Cloud size={58} strokeWidth={1.4} /></div>
        </div>
        <div className="art-copy">
          <h2>云资源工作台</h2>
          <p>按企业查看自己的角色与资源清单。</p>
        </div>
      </aside>
    </div>
  )
}

function WorkspacePreview() {
  const [company, setCompany] = useState<Company>('a')
  const activeCompany = companies[company]

  return (
    <div className="workspace">
      <div className="workspace-heading">
        <h1 id="preview-title" tabIndex={-1}>工作台预览</h1>
        <p>企业与角色均为示例数据。</p>
      </div>
      <section className="context-panel" aria-label="企业与角色">
        <div className="context-item">
          <span className="context-icon" aria-hidden="true"><Building2 size={21} /></span>
          <div className="context-content">
            <label htmlFor="company">当前企业</label>
            <select id="company" value={company} onChange={(event) => setCompany(event.target.value === 'b' ? 'b' : 'a')}>
              <option value="a">甲公司</option>
              <option value="b">乙公司</option>
            </select>
          </div>
        </div>
        <div className="context-item">
          <span className="context-icon" aria-hidden="true"><ShieldCheck size={22} /></span>
          <div className="context-content">
            <p className="context-label">当前角色</p>
            <div className="role" aria-live="polite">
              <strong>{activeCompany.roleName}</strong>
              <span className="role-badge">{activeCompany.role}</span>
            </div>
          </div>
        </div>
      </section>
      <section className="resource-panel" aria-labelledby="resource-title">
        <div className="resource-heading">
          <div>
            <h2 id="resource-title">资源清单</h2>
            <p>{activeCompany.name}的云资源</p>
          </div>
          <span className="resource-count">0 项资源</span>
        </div>
        <table>
          <thead><tr><th scope="col">资源名称</th><th scope="col">类型</th><th scope="col">区域</th><th scope="col">状态</th></tr></thead>
          <tbody><tr><td colSpan={4}>
            <div className="empty-state">
              <span className="empty-icon" aria-hidden="true"><Cloud size={30} strokeWidth={1.7} /></span>
              <strong>暂无资源</strong>
              <p>接入云账号并同步后，资源会显示在这里。</p>
            </div>
          </td></tr></tbody>
        </table>
      </section>
    </div>
  )
}

function SignedInWorkspace({ user, onSignOut }: { user: CurrentUser; onSignOut: () => void }) {
  const [pending, setPending] = useState(false)
  const [failed, setFailed] = useState(false)

  async function handleLogout() {
    setPending(true)
    setFailed(false)
    try {
      await signOut()
      onSignOut()
    } catch {
      setFailed(true)
    } finally {
      setPending(false)
    }
  }

  return (
    <div className="workspace">
      <div className="workspace-heading signed-in-heading">
        <div>
          <h1 tabIndex={-1}>工作台</h1>
          <p>已登录 <strong className="signed-in-username">{user.username}</strong></p>
        </div>
        <button type="button" className="session-button" onClick={handleLogout} disabled={pending}>
          <LogOut size={17} aria-hidden="true" /> {pending ? '退出中…' : failed ? '重试退出' : '退出登录'}
        </button>
      </div>
      {failed && <p className="request-error logout-error" role="alert">退出请求未完成，请重试。</p>}
      <section className="resource-panel" aria-labelledby="tenant-access-title">
        <div className="resource-heading">
          <h2 id="tenant-access-title">企业与资源</h2>
        </div>
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true"><Building2 size={28} strokeWidth={1.7} /></span>
          <strong>所属企业列表将在 Day 8 接入</strong>
          <a className="session-link" href="#preview">打开示例工作台预览 <ArrowUpRight size={16} aria-hidden="true" /></a>
        </div>
      </section>
    </div>
  )
}

function SessionStatus({ unavailable, retry }: { unavailable: boolean; retry: () => void }) {
  return (
    <section className="session-status" aria-labelledby="session-title">
      <h1 id="session-title" tabIndex={-1}>{unavailable ? '暂时无法检查登录状态' : '正在检查登录状态…'}</h1>
      {unavailable ? (
        <>
          <p className="intro" role="alert">请确认后端服务已启动，再重试连接。</p>
          <button className="session-button" type="button" onClick={retry}>重试连接</button>
          <a className="session-link" href="#preview">打开示例工作台预览 <ArrowUpRight size={16} aria-hidden="true" /></a>
        </>
      ) : <p className="intro" role="status">正在连接 CloudOps Hub。</p>}
    </section>
  )
}

export function App() {
  const preview = useSyncExternalStore(subscribeToHash, isPreviewPage)
  const [session, setSession] = useState<SessionState>({ status: 'loading' })
  const [check, setCheck] = useState(0)
  const main = useRef<HTMLElement>(null)
  const page = preview ? 'preview' : session.status
  const previousPage = useRef(page)

  useEffect(() => {
    const controller = new AbortController()
    readSession(controller.signal).then(
      (user) => {
        if (!controller.signal.aborted) setSession(user ? { status: 'signedIn', user } : { status: 'signedOut' })
      },
      () => {
        if (!controller.signal.aborted) setSession({ status: 'unavailable' })
      },
    )
    return () => controller.abort()
  }, [check])

  useEffect(() => {
    document.title = `${page === 'preview' ? '工作台预览' : page === 'signedIn' ? '工作台' : '登录'} · CloudOps Hub`
    if (previousPage.current !== page) {
      main.current?.querySelector('h1')?.focus()
      previousPage.current = page
    }
  }, [page])

  function retrySession() {
    setSession({ status: 'loading' })
    setCheck((attempt) => attempt + 1)
  }

  const signedIn = session.status === 'signedIn'

  return (
    <div className="app">
      <header className="topbar">
        <div className="page-frame topbar-inner">
          <Brand />
          {preview && <a className="back-link" href={signedIn ? '#workbench' : '#login'}>
            <ArrowLeft size={17} aria-hidden="true" /> {signedIn ? '返回工作台' : '返回登录'}
          </a>}
        </div>
      </header>
      <main ref={main} className={`page-frame ${preview || signedIn ? 'workspace-main' : 'login-main'}`}>
        {preview ? <WorkspacePreview /> : session.status === 'signedIn' ? (
          <SignedInWorkspace user={session.user} onSignOut={() => {
            setSession({ status: 'signedOut' })
            window.location.hash = '#login'
          }} />
        ) : session.status === 'signedOut' ? (
          <LoginPage onSignIn={(user) => {
            setSession({ status: 'signedIn', user })
            window.location.hash = '#workbench'
          }} />
        ) : <SessionStatus unavailable={session.status === 'unavailable'} retry={retrySession} />}
      </main>
    </div>
  )
}
