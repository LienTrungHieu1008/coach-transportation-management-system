import { ApiClientError, apiRequest, csrfManager } from '../api/httpClient'
import { isSessionUser, type LoginCredentials, type SessionUser } from './sessionTypes'

export type RegistrationInput = {
  fullName: string
  email: string
  phone: string
  password: string
  confirmPassword: string
}

export const authApi = {
  async register(input: RegistrationInput): Promise<void> {
    await apiRequest<void>('/auth/register', {
      method: 'POST',
      body: input,
      expectEmpty: true,
    })
  },

  async getSession(signal?: AbortSignal): Promise<SessionUser | null> {
    try {
      return await apiRequest<SessionUser>('/auth/session', {
        method: 'GET',
        signal,
        guard: isSessionUser,
        suppressUnauthorizedEvent: true,
      })
    } catch (error) {
      // Only 401 means there is no active session; 404/5xx/network/invalid responses must surface as errors.
      if (error instanceof ApiClientError && error.status === 401) {
        return null
      }
      throw error
    }
  },

  async login(credentials: LoginCredentials, signal?: AbortSignal): Promise<SessionUser> {
    let user: SessionUser
    try {
      user = await apiRequest<SessionUser>('/auth/login', {
        method: 'POST',
        body: {
          email: credentials.email.trim(),
          password: credentials.password,
        },
        signal,
        guard: isSessionUser,
        suppressUnauthorizedEvent: true,
      })
    } catch (error) {
      if (!(error instanceof ApiClientError && error.status === 409 &&
        error.body?.code === 'ALREADY_AUTHENTICATED')) {
        throw error
      }
      const existingUser = await authApi.getSession(signal)
      if (!existingUser) throw error
      user = existingUser
    }

    // Per PA5 C1_DECISIONS: refresh CSRF token immediately after login succeeds.
    try {
      await csrfManager.refreshToken(signal)
    } catch {
      csrfManager.clearToken()
    }

    return user
  },

  async logout(signal?: AbortSignal): Promise<void> {
    try {
      await apiRequest<void>('/auth/logout', {
        method: 'POST',
        signal,
        expectEmpty: true,
        suppressUnauthorizedEvent: true,
      })
    } catch (error) {
      // If session is already expired on server, treat logout as completed locally.
      if (!(error instanceof ApiClientError && error.status === 401)) {
        throw error
      }
    } finally {
      // Per PA5 C1_DECISIONS: refresh CSRF token after logout so the new anonymous session is valid.
      try {
        await csrfManager.refreshToken(signal)
      } catch {
        csrfManager.clearToken()
      }
    }
  },
}
