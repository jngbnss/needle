import { request } from "./client.js";

// 로그인·회원가입 관련 요청은 401이 와도 "세션 만료"가 아님
// (로그인 401 = 비밀번호 틀림, 내 정보 401 = 아직 로그인 안 함)
const AUTH_OPTIONS = { skipSessionExpiry: true }

export function login(email, password) {
    return request('/auth/login', { method: 'POST', body: { email, password }, ...AUTH_OPTIONS })
}

export function getMe() {
    return request('/auth/me', AUTH_OPTIONS)
}

export function logout() {
    return request('/auth/logout', { method: 'POST', ...AUTH_OPTIONS })
}

// 회원가입 (백엔드 API 아직 없음 — 주소/형식은 백엔드와 확정 후 맞추기)
export function signup(name, email, password) {
    return request('/auth/signup', { method: 'POST', body: { name, email, password }, ...AUTH_OPTIONS })
}
