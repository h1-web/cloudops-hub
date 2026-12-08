export type CurrentUser = { userId: number; username: string }

type CsrfToken = { headerName: string; token: string }

export class AuthApiError extends Error {
  constructor(readonly status: number, readonly code?: string) {
    super(code ?? `HTTP ${status}`)
  }
}

async function authRequest(endpoint: string, options: RequestInit = {}) {
  const response = await fetch(`/api/v1/auth/${endpoint}`, {
    ...options,
    credentials: 'same-origin',
    cache: 'no-store',
  })
  if (!response.ok) {
    const error: { code?: string } | null = await response.json().catch(() => null)
    throw new AuthApiError(response.status, error?.code)
  }
  return response
}

async function csrfHeaders() {
  const response = await authRequest('csrf')
  const { headerName, token }: CsrfToken = await response.json()
  return { [headerName]: token }
}

export async function readSession(signal?: AbortSignal): Promise<CurrentUser | null> {
  try {
    const response = await authRequest('me', { signal })
    return await response.json()
  } catch (error) {
    if (error instanceof AuthApiError && error.status === 401) return null
    throw error
  }
}

export async function signIn(username: string, password: string): Promise<CurrentUser> {
  const response = await authRequest('login', {
    method: 'POST',
    headers: await csrfHeaders(),
    body: new URLSearchParams({ username, password }),
  })
  return await response.json()
}

export async function signOut() {
  await authRequest('logout', { method: 'POST', headers: await csrfHeaders() })
}
