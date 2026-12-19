import { useEffect, useState } from 'react'
import { getSignupDepartments } from '../api/auth.js'

export default function DocumentScopeFields({ admin, scope, onChange, disabled }) {
    const [departments, setDepartments] = useState([])
    const [error, setError] = useState('')
    useEffect(() => {
        if (!admin || scope.visibility !== 'DEPARTMENT') return
        let ignore = false
        getSignupDepartments().then((list) => { if (!ignore) setDepartments(list) })
            .catch(() => { if (!ignore) setError('부서 목록을 불러오지 못했습니다. 화면을 새로고침해주세요.') })
        return () => { ignore = true }
    }, [admin, scope.visibility])
    return <fieldset disabled={disabled}>
        <legend>문서 공개 범위</legend>
        <label>공개 범위 <select value={scope.visibility} disabled={!admin}
            onChange={(event) => onChange({ visibility: event.target.value, departmentId: '' })}>
            {admin && <option value="COMPANY">전사 공개</option>}
            <option value="DEPARTMENT">부서 전용</option>
        </select></label>
        {!admin && <p>매니저는 본인 부서의 문서만 등록·관리할 수 있습니다.</p>}
        {admin && scope.visibility === 'DEPARTMENT' && <label>대상 부서
            <select value={scope.departmentId || ''} onChange={(event) => onChange({ ...scope, departmentId: event.target.value })}>
                <option value="">부서 선택</option>
                {departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}
            </select>
        </label>}
        {error && <p role="alert">{error}</p>}
    </fieldset>
}
