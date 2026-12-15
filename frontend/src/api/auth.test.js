import { beforeEach, describe, expect, it, vi } from 'vitest'
import { login, signup } from './auth.js'
import { request } from './client.js'

vi.mock('./client.js', () => ({ request: vi.fn() }))

describe('인증 요청 연결', () => {
    beforeEach(() => vi.resetAllMocks())

    it('로그인 성공 후 새 CSRF 토큰을 조회하고 회원 정보를 유지한다', async () => {
        const user = { id: 7, name: '회원', role: 'EMPLOYEE' }
        request.mockResolvedValueOnce(user).mockResolvedValueOnce({ token: 'new-token' })
        await expect(login('user@example.test', 'password1')).resolves.toEqual(user)
        expect(request.mock.calls.map((call) => call[0])).toEqual(['/auth/login', '/auth/csrf'])
    })

    it('실패한 로그인은 새 토큰 조회나 자동 재시도를 하지 않는다', async () => {
        request.mockRejectedValueOnce(new Error('로그인 실패'))
        await expect(login('user@example.test', 'wrong')).rejects.toThrow('로그인 실패')
        expect(request).toHaveBeenCalledTimes(1)
    })

    it('로그인 성공 후 토큰 조회만 실패해도 로그인 실패로 바꾸지 않는다', async () => {
        const user = { id: 7, role: 'EMPLOYEE' }
        request.mockResolvedValueOnce(user).mockRejectedValueOnce(new Error('연결 끊김'))
        await expect(login('user@example.test', 'password1')).resolves.toEqual(user)
        expect(request).toHaveBeenCalledTimes(2)
    })

    it('회원가입에 선택한 부서 번호를 포함한다', async () => {
        request.mockResolvedValueOnce({ status: 'PENDING' })
        await signup('회원', 'user@example.test', 'password1', 11)
        expect(request).toHaveBeenCalledWith('/auth/signup', expect.objectContaining({
            body: { name: '회원', email: 'user@example.test', password: 'password1', departmentId: 11 },
        }))
    })
})
