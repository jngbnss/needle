import { request } from './client.js'

export function getPendingUsers() {
    return request('/admin/users/pending')
}

export function approveUser(id, departmentId) {
    return request(`/admin/users/${id}/approve`, { method: 'POST', body: { departmentId } })
}

export function getDepartments() {
    return request('/admin/departments')
}

export function createDepartment(name) {
    return request('/admin/departments', { method: 'POST', body: { name } })
}
