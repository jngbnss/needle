import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AuthProvider, useAuth } from './AuthContext.jsx'
import { getMe, login as loginApi, logout as logoutApi } from '../api/auth.js'
import { setUnauthorizedHandler } from '../api/client.js'

// 실제 서버 대신 가짜 함수로 바꿔치기
vi.mock('../api/auth.js', () => ({ getMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
vi.mock('../api/client.js', () => ({ setUnauthorizedHandler: vi.fn() }))

// AuthContext 값을 화면에 글자로 보여주는 테스트용 컴포넌트
function AuthStatus() {
    const { user, isChecking, sessionExpired, login, logout } = useAuth()

    if (isChecking) return <p>확인 중</p>

    return (
        <div>
            <p>{user ? `사용자: ${user.name}` : '비로그인'}</p>
            <p>{sessionExpired ? '세션 만료' : '세션 정상'}</p>
            <button type="button" onClick={() => login('a@needle.com', 'password1')}>로그인</button>
            <button type="button" onClick={() => logout()}>로그아웃</button>
        </div>
    )
}

function renderAuth() {
    return render(
        <AuthProvider>
            <AuthStatus />
        </AuthProvider>
    )
}

// AuthProvider가 client.js에 등록한 "401이 오면 실행할 함수"를 꺼냄
function registeredUnauthorizedHandler() {
    const call = setUnauthorizedHandler.mock.calls.find(([handler]) => typeof handler === 'function')
    return call[0]
}

describe('AuthContext', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    describe('처음 켜질 때 로그인 확인', () => {
        it('로그인돼 있으면 사용자 정보를 채운다', async () => {
            getMe.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            renderAuth()

            expect(screen.getByText('확인 중')).toBeInTheDocument()
            expect(await screen.findByText('사용자: 강다영')).toBeInTheDocument()
        })

        it('로그인돼 있지 않으면 비로그인 상태가 된다', async () => {
            getMe.mockRejectedValue(Object.assign(new Error('로그인이 필요합니다.'), { status: 401 }))
            renderAuth()

            expect(await screen.findByText('비로그인')).toBeInTheDocument()
            expect(screen.getByText('세션 정상')).toBeInTheDocument()
        })
    })

    describe('세션 만료', () => {
        it('API에서 401이 오면 사용자 정보를 비우고 세션 만료로 표시한다', async () => {
            getMe.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            renderAuth()
            await screen.findByText('사용자: 강다영')

            act(() => registeredUnauthorizedHandler()())

            expect(screen.getByText('비로그인')).toBeInTheDocument()
            expect(screen.getByText('세션 만료')).toBeInTheDocument()
        })

        it('세션 만료 후 다시 로그인하면 만료 표시가 사라진다', async () => {
            getMe.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            loginApi.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            const user = userEvent.setup()
            renderAuth()
            await screen.findByText('사용자: 강다영')
            act(() => registeredUnauthorizedHandler()())

            await user.click(screen.getByRole('button', { name: '로그인' }))

            expect(await screen.findByText('사용자: 강다영')).toBeInTheDocument()
            expect(screen.getByText('세션 정상')).toBeInTheDocument()
        })

        it('화면이 사라지면 등록했던 처리 함수를 해제한다', async () => {
            getMe.mockResolvedValue(null)
            const { unmount } = renderAuth()
            await screen.findByText('비로그인')

            unmount()

            expect(setUnauthorizedHandler).toHaveBeenLastCalledWith(null)
        })
    })

    describe('로그아웃', () => {
        it('로그아웃 요청이 실패하면 로그인 상태를 유지한다', async () => {
            getMe.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            logoutApi.mockRejectedValue(new Error('서버에 연결할 수 없습니다.'))
            vi.spyOn(console, 'error').mockImplementation(() => {})
            const user = userEvent.setup()
            renderAuth()
            await screen.findByText('사용자: 강다영')

            await user.click(screen.getByRole('button', { name: '로그아웃' }))

            expect(screen.getByText('사용자: 강다영')).toBeInTheDocument()
        })
        it('서버 로그아웃이 성공하면 사용자 정보를 지운다', async () => {
            getMe.mockResolvedValue({ name: '강다영', role: 'EMPLOYEE' })
            logoutApi.mockResolvedValue(null)
            const user = userEvent.setup()
            renderAuth()
            await screen.findByText('사용자: 강다영')
            await user.click(screen.getByRole('button', { name: '로그아웃' }))
            expect(await screen.findByText('비로그인')).toBeInTheDocument()
        })
    })
})
