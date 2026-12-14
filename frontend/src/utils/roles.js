export const ROLES = {
    EMPLOYEE: 'EMPLOYEE',
    MANAGER: 'MANAGER',
    ADMIN: 'ADMIN',
}

export const ROLE_LABELS = {
    [ROLES.EMPLOYEE]: '직원',
    [ROLES.MANAGER]: '매니저',
    [ROLES.ADMIN]: '관리자',
}

// 문서 등록 같은 관리 기능을 쓸 수 있는 역할
export const MANAGE_ROLES = [ROLES.MANAGER, ROLES.ADMIN]

// 이 사용자가 관리 기능을 쓸 수 있는지
export function canManage(user) {
    return MANAGE_ROLES.includes(user?.role)
}
