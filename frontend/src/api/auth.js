import { request } from "./client.js";

export function login(email, password) {
    return request('/auth/login', { method: 'POST', body: { email, password } })
}

export function getMe() {
    return request('/auth/me')
}

export function logout() {
    return request('/auth/logout', { method: 'POST' })
}

export function signup(name, email, password) {
    return request('/auth/signup', { method: 'POST', body: { name, email, password } })
}
