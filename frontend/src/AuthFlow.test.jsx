import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import { render, screen, cleanup } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import App from './App.jsx'
import { AuthProvider } from './contexts/AuthContext.jsx'

// API 함수까지 실제로 사용하고 네트워크 경계(fetch)만 Mock으로 바꾼다.
let current
let approved
let registered
let version
const admin = { id: 1, name: '관리자', email: 'admin@example.test', role: 'ADMIN' }
const member = { id: 2, name: '신입', email: 'member@example.test', role: 'EMPLOYEE' }

function json(data, status = 200) {
    return new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } })
}

function mount(path = '/login') {
    return render(<MemoryRouter initialEntries={[path]}><AuthProvider><App /></AuthProvider></MemoryRouter>)
}

beforeEach(() => {
    current = null
    approved = false
    registered = false
    version = 1
    vi.stubGlobal('fetch', vi.fn(async (url, options) => {
        expect(options.credentials).toBe('include')
        const path = url.replace('/api', '')
        if (options.method === 'POST') {
            expect(options.headers['X-CSRF-TOKEN']).toBe(`token-${version}`)
        }
        if (path === '/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: `token-${version}` })
        if (path === '/auth/me') return current ? json(current) : json({}, 401)
        if (path === '/auth/signup-departments') return json([{ id: 10, name: '개발팀' }])
        if (path === '/auth/signup') {
            const body = JSON.parse(options.body)
            expect(body.departmentId).toBeUndefined()
            registered = true
            return json({}, 201)
        }
        if (path === '/auth/login') {
            const body = JSON.parse(options.body)
            if (body.email === admin.email) current = admin
            else if (body.email === member.email && registered && approved) current = member
            else return json({ error: { code: 'ACCOUNT_PENDING', message: '가입 승인 대기 중입니다.' } }, 403)
            version += 1
            return json(current)
        }
        if (path === '/admin/departments') return json([{ id: 10, name: '개발팀' }])
        if (path === '/admin/users/pending') {
            if (current?.role !== 'ADMIN') return json({}, 403)
            return json(registered && !approved ? [member] : [])
        }
        if (path === '/admin/users/2/approve') {
            if (current?.role !== 'ADMIN') return json({}, 403)
            expect(JSON.parse(options.body).departmentId).toBe(10)
            approved = true
            return new Response(null, { status: 204 })
        }
        if (path === '/auth/logout') {
            current = null
            version += 1
            return new Response(null, { status: 204 })
        }
        throw new Error(`예상하지 못한 요청: ${path}`)
    }))
})

afterEach(() => { cleanup(); vi.unstubAllGlobals() })

async function login(user, email) {
    await user.clear(screen.getByLabelText('이메일'))
    await user.type(screen.getByLabelText('이메일'), email)
    await user.clear(screen.getByLabelText('비밀번호'))
    await user.type(screen.getByLabelText('비밀번호'), 'password1234')
    await user.click(screen.getByRole('button', { name: '로그인' }))
}

describe('인증 흐름: 실제 화면 + Mock API', () => {
    it('회원가입 → 승인 대기 → 관리자 승인 → 로그인 → 화면 재진입 → 로그아웃', async () => {
        const user = userEvent.setup()
        let view = mount('/signup')
        await user.type(await screen.findByLabelText('이름'), member.name)
        await user.type(screen.getByLabelText('이메일'), member.email)
        await user.type(screen.getByLabelText('비밀번호', { exact: true }), 'password1234')
        await user.type(screen.getByLabelText('비밀번호 확인'), 'password1234')
        await user.click(screen.getByRole('button', { name: '회원가입' }))
        await screen.findByText('가입 신청이 접수되었습니다. 관리자 승인 후 로그인해주세요.')
        await login(user, member.email)
        await screen.findByText('가입 승인 대기 중입니다.')

        await login(user, admin.email)
        await user.click(await screen.findByRole('link', { name: '가입 승인' }))
        await screen.findByRole('button', { name: '신입 승인' })
        await user.selectOptions(screen.getByLabelText('신입 부서'), '10')
        await user.click(screen.getByRole('button', { name: '신입 승인' }))
        await screen.findByText('가입을 승인했습니다.')
        await user.click(screen.getByRole('button', { name: '로그아웃' }))
        await screen.findByRole('heading', { name: 'Needle 로그인' })

        await login(user, member.email)
        await screen.findByRole('heading', { name: '신입님, 환영합니다!' })
        expect(screen.queryByRole('link', { name: '가입 승인' })).not.toBeInTheDocument()
        view.unmount()
        view = mount('/') // 메모리의 사용자 정보를 버리고 /me로 복원한다.
        await screen.findByRole('heading', { name: '신입님, 환영합니다!' })
        await user.click(screen.getByRole('button', { name: '로그아웃' }))
        await screen.findByRole('heading', { name: 'Needle 로그인' })
        view.unmount()
        mount('/')
        await screen.findByRole('heading', { name: 'Needle 로그인' })
    })

    it('일반 회원은 관리자 주소에 직접 접근해도 승인 화면을 볼 수 없다', async () => {
        current = member
        mount('/admin/approvals')
        await screen.findByRole('heading', { name: '접근 권한이 없습니다' })
        expect(fetch.mock.calls.some(([url]) => url.includes('/admin/users'))).toBe(false)
    })

    it('만료된 세션으로 화면에 재진입하면 로그인 화면으로 돌아간다', async () => {
        mount('/')
        await screen.findByRole('heading', { name: 'Needle 로그인' })
    })
})
