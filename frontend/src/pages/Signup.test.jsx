import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import Signup from './Signup.jsx'
import { signup, getSignupDepartments } from '../api/auth.js'
import { useAuth } from '../contexts/AuthContext.jsx'

// 실제 서버 대신 가짜 함수로 바꿔치기 (테스트마다 응답을 직접 정함)
vi.mock('../api/auth.js', () => ({ signup: vi.fn(), getSignupDepartments: vi.fn() }))
vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))

// /signup 화면을 띄움. 이동했는지 확인하려고 /login, / 자리에 간단한 글자를 둠
function renderSignup() {
    render(
        <MemoryRouter initialEntries={['/signup']}>
            <Routes>
                <Route path="/signup" element={<Signup />} />
                <Route path="/login" element={<p>로그인 페이지</p>} />
                <Route path="/" element={<p>홈 페이지</p>} />
            </Routes>
        </MemoryRouter>
    )
}

// 입력칸 4개를 채움. 빈 문자열인 칸은 건너뜀
async function fillForm(user, { name = '', email = '', password = '', passwordConfirm = '', departmentId = '11' }) {
    if (name) await user.type(screen.getByLabelText('이름'), name)
    if (email) await user.type(screen.getByLabelText('이메일'), email)
    if (password) await user.type(screen.getByLabelText('비밀번호'), password)
    if (passwordConfirm) await user.type(screen.getByLabelText('비밀번호 확인'), passwordConfirm)
    if (departmentId) {
        await screen.findByRole('option', { name: '개발팀' })
        await user.selectOptions(screen.getByLabelText('소속 부서'), departmentId)
    }
}

const VALID = { name: '강다영', email: 'new@needle.com', password: 'password1', passwordConfirm: 'password1' }

describe('회원가입 화면', () => {
    beforeEach(() => {
        vi.clearAllMocks()
        getSignupDepartments.mockResolvedValue([{ id: 11, name: '개발팀' }])
        // 기본: 로그인 안 한 상태
        useAuth.mockReturnValue({ user: null, isChecking: false })
    })

    describe('입력 검증 (서버 요청 전)', () => {
        it('부서를 선택하지 않으면 가입 요청을 보내지 않는다', async () => {
            const user = userEvent.setup()
            renderSignup()
            await fillForm(user, { ...VALID, departmentId: '' })
            await user.click(screen.getByRole('button', { name: '회원가입' }))
            expect(screen.getByRole('alert')).toHaveTextContent('소속 부서를 선택해주세요.')
            expect(signup).not.toHaveBeenCalled()
        })

        it('가입 가능한 부서가 없으면 관리자 문의를 안내한다', async () => {
            getSignupDepartments.mockResolvedValueOnce([])
            renderSignup()
            expect(await screen.findByText(/가입 가능한 부서가 없습니다/)).toBeInTheDocument()
        })

        it('부서 목록 조회 실패 후 다시 시도할 수 있다', async () => {
            getSignupDepartments.mockRejectedValueOnce(new Error('연결 실패'))
            const user = userEvent.setup()
            renderSignup()
            await user.click(await screen.findByRole('button', { name: '다시 시도' }))
            expect(await screen.findByRole('option', { name: '개발팀' })).toBeInTheDocument()
            expect(getSignupDepartments).toHaveBeenCalledTimes(2)
        })

        it('빈 칸이 있으면 안내하고 요청을 보내지 않는다', async () => {
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, { ...VALID, name: '' })
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(screen.getByRole('alert')).toHaveTextContent('모든 항목을 입력해주세요.')
            expect(signup).not.toHaveBeenCalled()
        })

        it('이메일 형식이 틀리면 안내한다', async () => {
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, { ...VALID, email: 'abc' })
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(screen.getByRole('alert')).toHaveTextContent('이메일 형식이 올바르지 않습니다.')
            expect(signup).not.toHaveBeenCalled()
        })

        it('비밀번호가 8자 미만이면 안내한다', async () => {
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, { ...VALID, password: '1234567', passwordConfirm: '1234567' })
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(screen.getByRole('alert')).toHaveTextContent('비밀번호는 8자 이상이어야 합니다.')
            expect(signup).not.toHaveBeenCalled()
        })

        it('비밀번호와 확인이 다르면 안내한다', async () => {
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, { ...VALID, passwordConfirm: 'different1' })
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(screen.getByRole('alert')).toHaveTextContent('비밀번호가 일치하지 않습니다.')
            expect(signup).not.toHaveBeenCalled()
        })
    })

    describe('서버 요청', () => {
        it('가입에 성공하면 입력값으로 요청하고 로그인 화면으로 이동한다', async () => {
            signup.mockResolvedValue({})
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, VALID)
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(signup).toHaveBeenCalledWith('강다영', 'new@needle.com', 'password1', 11)
            expect(await screen.findByText('로그인 페이지')).toBeInTheDocument()
        })

        it('이미 가입된 이메일(409)이면 안내하고 입력값을 유지한다', async () => {
            signup.mockRejectedValue(Object.assign(new Error('Conflict'), { status: 409 }))
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, VALID)
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(await screen.findByRole('alert')).toHaveTextContent('이미 가입된 이메일입니다.')
            expect(screen.getByLabelText('이름')).toHaveValue('강다영')
            expect(screen.getByLabelText('이메일')).toHaveValue('new@needle.com')
        })

        it('그 외 실패는 서버 메시지를 보여준다', async () => {
            signup.mockRejectedValue(Object.assign(new Error('요청에 실패했습니다. (500)'), { status: 500 }))
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, VALID)
            await user.click(screen.getByRole('button', { name: '회원가입' }))

            expect(await screen.findByRole('alert')).toHaveTextContent('요청에 실패했습니다. (500)')
        })

        it('요청 중에는 버튼이 비활성화되고 여러 번 눌러도 한 번만 요청한다', async () => {
            signup.mockReturnValue(new Promise(() => {})) // 응답이 끝나지 않는 요청
            const user = userEvent.setup()
            renderSignup()

            await fillForm(user, VALID)
            const button = screen.getByRole('button', { name: '회원가입' })
            await user.click(button)
            await user.click(button)

            expect(screen.getByRole('button', { name: '가입 중...' })).toBeDisabled()
            expect(signup).toHaveBeenCalledTimes(1)
        })
    })

    it('이미 로그인한 사용자는 홈으로 이동한다', () => {
        useAuth.mockReturnValue({ user: { name: '테스트' }, isChecking: false })
        renderSignup()

        expect(screen.getByText('홈 페이지')).toBeInTheDocument()
    })
})
