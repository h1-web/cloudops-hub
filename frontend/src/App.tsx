import { ArrowLeft, ArrowUpRight, Building2, Cloud, Database, Info, Layers3, LockKeyhole, ShieldCheck, UserRound } from 'lucide-react'
import { useEffect, useRef, useState, useSyncExternalStore } from 'react'

const companies = {
  a: { name: '甲公司', role: 'ADMIN', roleName: '管理员' },
  b: { name: '乙公司', role: 'MEMBER', roleName: '普通成员' },
} as const

type Company = keyof typeof companies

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

function LoginPage() {
  return (
    <div className="login-card">
      <section className="login-content" aria-labelledby="login-title">
        <span className="login-icon" aria-hidden="true"><LockKeyhole size={25} /></span>
        <h1 id="login-title" tabIndex={-1}>登录控制台</h1>
        <p className="intro">使用企业账号访问你的云资源工作台。</p>
        <form onSubmit={(event) => event.preventDefault()} aria-describedby="login-status">
          <fieldset disabled>
            <label htmlFor="username">企业用户名</label>
            <div className="input-wrap">
              <UserRound size={17} aria-hidden="true" />
              <input id="username" type="text" placeholder="企业用户名" />
            </div>
            <label htmlFor="password">密码</label>
            <div className="input-wrap">
              <LockKeyhole size={17} aria-hidden="true" />
              <input id="password" type="password" placeholder="账号密码" />
            </div>
            <button className="login-submit" type="submit">登录</button>
          </fieldset>
        </form>
        <p id="login-status" className="login-note"><Info size={16} aria-hidden="true" /> 登录功能将在 Day 7 接入</p>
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

export function App() {
  const preview = useSyncExternalStore(subscribeToHash, isPreviewPage)
  const main = useRef<HTMLElement>(null)
  const previousPage = useRef(preview)

  useEffect(() => {
    document.title = `${preview ? '工作台预览' : '登录'} · CloudOps Hub`
    if (previousPage.current !== preview) {
      main.current?.querySelector('h1')?.focus()
      previousPage.current = preview
    }
  }, [preview])

  return (
    <div className="app">
      <header className="topbar">
        <div className="page-frame topbar-inner">
          <Brand />
          {preview && <a className="back-link" href="#login"><ArrowLeft size={17} aria-hidden="true" /> 返回登录</a>}
        </div>
      </header>
      <main ref={main} className={`page-frame ${preview ? 'workspace-main' : 'login-main'}`}>
        {preview ? <WorkspacePreview /> : <LoginPage />}
      </main>
    </div>
  )
}
