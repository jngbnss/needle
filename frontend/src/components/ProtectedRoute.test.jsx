import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import ProtectedRoute from './ProtectedRoute.jsx'
import { useAuth } from '../contexts/AuthContext.jsx'
import { MANAGE_ROLES } from '../utils/roles.js'

vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))

// /secret 주소에서 ProtectedRoute를 띄움. allowedRoles는 테스트마다 다르게 줌
function renderGuard(allowedRoles) {
    render(
        <MemoryRouter initialEntries={['/secret']}>
            <Routes>
                <Route
                    path="/secret"
                    element={
                        <ProtectedRoute allowedRoles={allowedRoles}>
                            <p>보호된 내용</p>
                        </ProtectedRoute>
                    }
                />
                <Route path="/login" element={<p>로그인 페이지</p>} />
            </Routes>
        </MemoryRouter>
    )
}

function loginAs(role) {
    useAuth.mockReturnValue({ user: { name: '강다영', role }, isChecking: false })
}

describe('ProtectedRoute', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    describe('로그인 확인', () => {
        it('로그인 확인 중에는 로딩을 보여주고 내용은 숨긴다', () => {
            useAuth.mockReturnValue({ user: null, isChecking: true })
            renderGuard()

            expect(screen.getByText('로딩 중...')).toBeInTheDocument()
            expect(screen.queryByText('보호된 내용')).not.toBeInTheDocument()
        })

        it('로그인하지 않았으면 로그인 화면으로 이동한다', () => {
            useAuth.mockReturnValue({ user: null, isChecking: false })
            renderGuard()

            expect(screen.getByText('로그인 페이지')).toBeInTheDocument()
        })

        it('역할 제한이 없으면 로그인한 누구나 볼 수 있다', () => {
            loginAs('EMPLOYEE')
            renderGuard()

            expect(screen.getByText('보호된 내용')).toBeInTheDocument()
        })
    })

    describe('역할 확인 (매니저·관리자 전용)', () => {
        it('직원은 권한 없음 화면을 보고 내용은 보지 못한다', () => {
            loginAs('EMPLOYEE')
            renderGuard(MANAGE_ROLES)

            expect(screen.getByRole('heading', { name: '접근 권한이 없습니다' })).toBeInTheDocument()
            expect(screen.getByRole('link', { name: '홈으로 돌아가기' })).toHaveAttribute('href', '/')
            expect(screen.queryByText('보호된 내용')).not.toBeInTheDocument()
        })

        it.each(['MANAGER', 'ADMIN'])('%s는 내용을 볼 수 있다', (role) => {
            loginAs(role)
            renderGuard(MANAGE_ROLES)

            expect(screen.getByText('보호된 내용')).toBeInTheDocument()
        })

        it('역할 정보가 없는 사용자는 권한 없음 화면을 본다', () => {
            useAuth.mockReturnValue({ user: { name: '강다영' }, isChecking: false })
            renderGuard(MANAGE_ROLES)

            expect(screen.getByRole('heading', { name: '접근 권한이 없습니다' })).toBeInTheDocument()
        })

        it('권한 없음은 로그인 화면으로 보내지 않는다', () => {
            loginAs('EMPLOYEE')
            renderGuard(MANAGE_ROLES)

            expect(screen.queryByText('로그인 페이지')).not.toBeInTheDocument()
        })
    })
})
