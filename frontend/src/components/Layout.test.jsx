import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import Layout from './Layout.jsx'
import { useAuth } from '../contexts/AuthContext.jsx'

// 실제 로그인 상태 대신 테스트마다 사용자를 직접 정함
vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))

const logout = vi.fn()

// 역할만 바꿔서 사용자를 만듦
function loginAs(role, name = '강다영') {
    useAuth.mockReturnValue({ user: { name, email: 'user@needle.com', role }, logout })
}

// path 주소에서 Layout을 띄움. 각 페이지 자리에는 구분용 글자를 둠
function renderLayout(path = '/') {
    render(
        <MemoryRouter initialEntries={[path]}>
            <Routes>
                <Route element={<Layout />}>
                    <Route path="/" element={<p>홈 내용</p>} />
                    <Route path="/documents" element={<p>문서함 내용</p>} />
                    <Route path="/documents/new" element={<p>문서 등록 내용</p>} />
                </Route>
                <Route path="/login" element={<p>로그인 페이지</p>} />
            </Routes>
        </MemoryRouter>
    )
}

// 메뉴 영역 안의 링크 이름만 모음
function menuNames() {
    const nav = screen.getByRole('navigation', { name: '메인 메뉴' })
    return Array.from(nav.querySelectorAll('a')).map((link) => link.textContent)
}

describe('공통 레이아웃', () => {
    beforeEach(() => {
        vi.clearAllMocks()
        logout.mockResolvedValue(undefined)
    })

    describe('역할별 메뉴', () => {
        it('직원에게는 홈, 문서함, AI 질문만 보인다', () => {
            loginAs('EMPLOYEE')
            renderLayout()

            expect(menuNames()).toEqual(['홈', '문서함', 'AI 질문'])
        })

        it.each([
            ['MANAGER', '매니저'],
            ['ADMIN', '관리자'],
        ])('%s에게는 역할에 맞는 관리 메뉴가 보인다', (role) => {
            loginAs(role)
            renderLayout()

            const expected = ['홈', '문서함', 'AI 질문', '문서 등록']
            if (role === 'ADMIN') expected.push('가입 승인')
            expect(menuNames()).toEqual(expected)
        })

        it('역할을 모르는 사용자는 관리 메뉴를 보지 못한다', () => {
            loginAs('UNKNOWN')
            renderLayout()

            expect(menuNames()).toEqual(['홈', '문서함', 'AI 질문'])
        })
    })

    describe('사용자 정보', () => {
        it.each([
            ['EMPLOYEE', '직원'],
            ['MANAGER', '매니저'],
            ['ADMIN', '관리자'],
        ])('%s 역할은 "%s"로 표시한다', (role, label) => {
            loginAs(role)
            renderLayout()

            expect(screen.getByText('강다영')).toBeInTheDocument()
            expect(screen.getByText(label)).toBeInTheDocument()
        })

        it('모르는 역할은 받은 값을 그대로 표시한다', () => {
            loginAs('UNKNOWN')
            renderLayout()

            expect(screen.getByText('UNKNOWN')).toBeInTheDocument()
        })
    })

    describe('화면 이동', () => {
        it('현재 주소의 페이지 내용을 헤더 아래에 보여준다', () => {
            loginAs('EMPLOYEE')
            renderLayout('/documents')

            expect(screen.getByText('문서함 내용')).toBeInTheDocument()
        })

        it('메뉴를 누르면 해당 페이지로 이동한다', async () => {
            loginAs('EMPLOYEE')
            const user = userEvent.setup()
            renderLayout('/')

            await user.click(screen.getByRole('link', { name: '문서함' }))

            expect(screen.getByText('문서함 내용')).toBeInTheDocument()
        })

        it('지금 보고 있는 메뉴만 강조한다', () => {
            loginAs('EMPLOYEE')
            renderLayout('/documents')

            expect(screen.getByRole('link', { name: '문서함' })).toHaveClass('active')
            expect(screen.getByRole('link', { name: '홈' })).not.toHaveClass('active')
        })

        it('문서 등록 페이지에서는 문서함 메뉴를 강조하지 않는다', () => {
            loginAs('MANAGER')
            renderLayout('/documents/new')

            expect(screen.getByRole('link', { name: '문서 등록' })).toHaveClass('active')
            expect(screen.getByRole('link', { name: '문서함' })).not.toHaveClass('active')
        })
    })

    describe('로그아웃', () => {
        it('실패하면 현재 화면에서 안내하고 다시 시도할 수 있다', async () => {
            logout.mockResolvedValue(false)
            loginAs('EMPLOYEE')
            const user = userEvent.setup()
            renderLayout()
            await user.click(screen.getByRole('button', { name: '로그아웃' }))
            expect(await screen.findByRole('alert')).toHaveTextContent('로그아웃하지 못했습니다.')
            expect(screen.getByRole('button', { name: '로그아웃' })).toBeEnabled()
            expect(screen.queryByText('로그인 페이지')).not.toBeInTheDocument()

            logout.mockResolvedValue(true)
            await user.click(screen.getByRole('button', { name: '로그아웃' }))
            expect(await screen.findByText('로그인 페이지')).toBeInTheDocument()
        })
        it('로그아웃하면 로그인 화면으로 이동한다', async () => {
            loginAs('EMPLOYEE')
            const user = userEvent.setup()
            renderLayout()

            await user.click(screen.getByRole('button', { name: '로그아웃' }))

            expect(logout).toHaveBeenCalledTimes(1)
            expect(await screen.findByText('로그인 페이지')).toBeInTheDocument()
        })

        it('로그아웃 중에는 버튼이 비활성화되고 여러 번 눌러도 한 번만 요청한다', async () => {
            logout.mockReturnValue(new Promise(() => {})) // 끝나지 않는 로그아웃 요청
            loginAs('EMPLOYEE')
            const user = userEvent.setup()
            renderLayout()

            const button = screen.getByRole('button', { name: '로그아웃' })
            await user.click(button)
            await user.click(button)

            expect(screen.getByRole('button', { name: '로그아웃 중...' })).toBeDisabled()
            expect(logout).toHaveBeenCalledTimes(1)
        })
    })
})
