import { request } from "./client.js";

// 로그인·회원가입 관련 요청은 401이 와도 "세션 만료"가 아님
// (로그인 401 = 비밀번호 틀림, 내 정보 401 = 아직 로그인 안 함)
const AUTH_OPTIONS = { skipSessionExpiry: true }

export async function login(email, password) {
    const user = await request('/auth/login', { method: 'POST', body: { email, password }, ...AUTH_OPTIONS })
    // 로그인 성공 시 서버가 이전 토큰을 폐기하므로 새 토큰을 확인한다.
    try {
        await request('/auth/csrf', AUTH_OPTIONS)
    } catch {
        // 로그인은 이미 성공했다. 다음 변경 요청은 토큰을 다시 조회하며 실패 시 전송하지 않는다.
    }
    return user
}

export function getMe() {
    return request('/auth/me', AUTH_OPTIONS)
}

export function logout() {
    return request('/auth/logout', { method: 'POST', ...AUTH_OPTIONS })
}

export function getSignupDepartments() {
    return request('/auth/signup-departments', AUTH_OPTIONS)
}

export function signup(name, email, password, departmentId) {
    return request('/auth/signup', { method: 'POST', body: { name, email, password, departmentId }, ...AUTH_OPTIONS })
}
