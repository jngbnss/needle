import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import Login from './Login.jsx'
import { useAuth } from '../contexts/AuthContext.jsx'

vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))

const login = vi.fn()

// 로그인 화면의 AuthContext 상태를 정함 (기본: 로그인 안 함, 세션 정상)
function setAuth(overrides = {}) {
    useAuth.mockReturnValue({ login, user: null, isChecking: false, sessionExpired: false, ...overrides })
}

// state: 회원가입에서 넘어올 때처럼 이동 정보를 함께 줄 수 있음
function renderLogin(state) {
    render(
        <MemoryRouter initialEntries={[{ pathname: '/login', state }]}>
            <Routes>
                <Route path="/login" element={<Login />} />
                <Route path="/" element={<p>홈 페이지</p>} />
            </Routes>
        </MemoryRouter>
    )
}

async function submit(user, email, password) {
    if (email) await user.type(screen.getByLabelText('이메일'), email)
    if (password) await user.type(screen.getByLabelText('비밀번호'), password)
    await user.click(screen.getByRole('button', { name: '로그인' }))
}

describe('로그인 화면', () => {
    beforeEach(() => {
        vi.clearAllMocks()
        setAuth()
    })

    describe('안내 메시지', () => {
        it('세션이 만료돼서 왔으면 다시 로그인하라고 안내한다', () => {
            setAuth({ sessionExpired: true })
            renderLogin()

            expect(screen.getByText('세션이 만료되었습니다. 다시 로그인해주세요.')).toBeInTheDocument()
        })

        it('세션 만료가 아니면 만료 안내를 보여주지 않는다', () => {
            renderLogin()

            expect(screen.queryByText('세션이 만료되었습니다. 다시 로그인해주세요.')).not.toBeInTheDocument()
        })

        it('회원가입 직후에는 가입 완료 안내와 이메일을 미리 채운다', () => {
            renderLogin({ signupEmail: 'new@needle.com' })

            expect(screen.getByText(/관리자 승인 후 로그인/)).toBeInTheDocument()
            expect(screen.getByLabelText('이메일')).toHaveValue('new@needle.com')
        })
    })

    describe('로그인 요청', () => {
        it('빈 칸이 있으면 요청하지 않고 안내한다', async () => {
            const user = userEvent.setup()
            renderLogin()

            await submit(user, 'test@needle.com', '')

            expect(screen.getByText('이메일과 비밀번호를 모두 입력해주세요')).toBeInTheDocument()
            expect(login).not.toHaveBeenCalled()
        })

        it('로그인에 성공하면 홈으로 이동한다', async () => {
            login.mockResolvedValue(undefined)
            const user = userEvent.setup()
            renderLogin()

            await submit(user, 'test@needle.com', '1234')

            expect(login).toHaveBeenCalledWith('test@needle.com', '1234')
            expect(await screen.findByText('홈 페이지')).toBeInTheDocument()
        })

        it('비밀번호가 틀리면 서버 메시지를 보여주고 입력값을 유지한다', async () => {
            login.mockRejectedValue(Object.assign(new Error('이메일 또는 비밀번호가 올바르지 않습니다.'), { status: 401 }))
            const user = userEvent.setup()
            renderLogin()

            await submit(user, 'test@needle.com', 'wrong')

            expect(await screen.findByText('이메일 또는 비밀번호가 올바르지 않습니다.')).toBeInTheDocument()
            expect(screen.getByLabelText('이메일')).toHaveValue('test@needle.com')
        })

        it('서버에 연결하지 못하면 비밀번호 오류와 다른 메시지를 보여준다', async () => {
            login.mockRejectedValue(Object.assign(new Error('서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.'), { status: 0 }))
            const user = userEvent.setup()
            renderLogin()

            await submit(user, 'test@needle.com', '1234')

            expect(await screen.findByText('서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.')).toBeInTheDocument()
            expect(screen.queryByText('이메일 또는 비밀번호가 올바르지 않습니다.')).not.toBeInTheDocument()
        })

        it('요청 중에는 버튼이 비활성화되고 여러 번 눌러도 한 번만 요청한다', async () => {
            login.mockReturnValue(new Promise(() => {})) // 끝나지 않는 요청
            const user = userEvent.setup()
            renderLogin()

            await submit(user, 'test@needle.com', '1234')
            await user.click(screen.getByRole('button', { name: '로그인 중...' }))

            expect(screen.getByRole('button', { name: '로그인 중...' })).toBeDisabled()
            expect(login).toHaveBeenCalledTimes(1)
        })
    })

    it('이미 로그인한 사용자는 홈으로 이동한다', () => {
        setAuth({ user: { name: '강다영' } })
        renderLogin()

        expect(screen.getByText('홈 페이지')).toBeInTheDocument()
    })
})
