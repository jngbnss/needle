import { useState } from "react";
import { NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../contexts/AuthContext.jsx'
import { canManage, ROLE_LABELS } from "../utils/roles.js"
import './Layout.css'

// 메뉴 목록 > manageOnly가 true인 메뉴는 매니저와 관리자에게만 보임
const MENUS = [
    { to: '/', label: '홈', end: true },
    { to: '/documents', label: '문서함', end: true },
    { to: '/chat', label: 'AI 질문' },
    { to: '/documents/new', label: '문서 등록', manageOnly: true },
    { to: '/admin/approvals', label: '가입 승인', adminOnly: true },
]

// 로그인 후 모든 페이지에 공통으로 보이는 틀(헤더 + 본문)
function Layout() {
    const { user, logout } = useAuth()
    const navigate = useNavigate()
    const [isLoggingOut, setIsLoggingOut] = useState(false)
    const [logoutError, setLogoutError] = useState('')

    // 역할에 맞는 메뉴만 남김
    const visibleMenus = MENUS.filter((menu) =>
        (!menu.manageOnly || canManage(user)) && (!menu.adminOnly || user.role === 'ADMIN'))

    const handleLogout = async () => {
        if (isLoggingOut) return
        setIsLoggingOut(true)
        setLogoutError('')
        const succeeded = await logout()
        if (succeeded === false) {
            setLogoutError('로그아웃하지 못했습니다. 연결을 확인하고 다시 시도해주세요.')
            setIsLoggingOut(false)
            return
        }
        navigate('/login', { replace: true })
    }

    return (
        <div className="layout">
            <header className="layout-header">
                <span className="layout-logo">Needle</span>

                <nav className="layout-nav" aria-label="메인 메뉴">
                    {visibleMenus.map((menu) => (
                        <NavLink
                            key={menu.to}
                            to={menu.to}
                            end={menu.end}
                            className={({ isActive }) => (isActive ? 'layout-menu active' : 'layout-menu')}
                        >
                            {menu.label}
                        </NavLink>
                    ))}
                </nav>

                <div className="layout-user">
                    <span>
                        {user.name}
                        <span className="layout-role">{ROLE_LABELS[user.role] ?? user.role}</span>
                    </span>
                    <button type="button" onClick={handleLogout} disabled={isLoggingOut}>
                        {isLoggingOut ? '로그아웃 중...' : '로그아웃'}
                    </button>
                </div>
            </header>

            <main className="layout-main">
                {logoutError && <p role="alert">{logoutError}</p>}
                <Outlet />
            </main>
        </div>
    )
}

export default Layout
