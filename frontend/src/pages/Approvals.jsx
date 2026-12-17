import { useEffect, useState } from 'react'
import { getPendingUsers, approveUser, getDepartments, createDepartment } from '../api/admin.js'

export default function Approvals() {
    const [users, setUsers] = useState([])
    const [departments, setDepartments] = useState([])
    const [selected, setSelected] = useState({})
    const [departmentName, setDepartmentName] = useState('')
    const [adding, setAdding] = useState(false)
    const [loading, setLoading] = useState(true)
    const [error, setError] = useState('')
    const [notice, setNotice] = useState('')
    const [busyId, setBusyId] = useState(null)
    const [reload, setReload] = useState(0)
    const busy = loading || busyId !== null || adding

    useEffect(() => {
        let ignore = false
        Promise.all([getPendingUsers(), getDepartments()]).then(([members, list]) => {
            if (!ignore) {
                setUsers(members)
                setDepartments(list)
                setSelected({})
            }
        }).catch((err) => {
            if (!ignore) setError(err.message)
        }).finally(() => {
            if (!ignore) setLoading(false)
        })
        return () => { ignore = true }
    }, [reload])

    async function approve(id) {
        if (busy) return
        if (!selected[id]) {
            setError('승인할 회원의 부서를 선택해주세요.')
            return
        }
        setBusyId(id)
        setError('')
        setNotice('')
        try {
            await approveUser(id, Number(selected[id]))
            setUsers((current) => current.filter((member) => member.id !== id))
            setNotice('가입을 승인했습니다.')
        } catch (err) {
            setError(err.message)
        } finally {
            setBusyId(null)
        }
    }

    async function addDepartment(event) {
        event.preventDefault()
        if (busy || !departmentName.trim()) return
        setAdding(true)
        setError('')
        setNotice('')
        try {
            const department = await createDepartment(departmentName.trim())
            setDepartments((current) => [...current.filter((item) => item.id !== department.id), department])
            setDepartmentName('')
            setNotice('부서를 등록했습니다. 회원의 부서를 선택하고 승인해주세요.')
        } catch (err) {
            setError(err.message)
        } finally {
            setAdding(false)
        }
    }

    return <section>
        <h1>가입 승인</h1>
        <button disabled={busy} onClick={() => {
            setError(''); setNotice(''); setLoading(true); setReload((value) => value + 1)
        }}>목록 새로고침</button>
        <form onSubmit={addDepartment}>
            <label htmlFor="new-department">새 부서 이름</label>
            <input id="new-department" value={departmentName} maxLength={100} disabled={busy}
                onChange={(event) => setDepartmentName(event.target.value)} />
            <button disabled={busy || !departmentName.trim()}>{adding ? '등록 중...' : '부서 추가'}</button>
        </form>
        {loading && <p role="status">불러오는 중...</p>}
        {error && <p role="alert">{error}</p>}
        {notice && <p role="status">{notice}</p>}
        {!loading && !error && users.length === 0 && <p>승인 대기 회원이 없습니다.</p>}
        {!loading && departments.length === 0 && <p>부서를 추가한 뒤 승인해주세요. 가입 신청은 부서 없이 가능합니다.</p>}
        <ul>{users.map((member) => <li key={member.id}>
            {member.name} ({member.email}){' '}
            <select aria-label={`${member.name} 부서`} value={selected[member.id] || ''} disabled={busy}
                onChange={(event) => setSelected({ ...selected, [member.id]: event.target.value })}>
                <option value="">부서 선택</option>
                {departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}
            </select>
            <button disabled={busy} onClick={() => approve(member.id)}
                aria-label={`${member.name} 승인`}>
                {busyId === member.id ? '승인 중...' : '승인'}
            </button>
        </li>)}</ul>
    </section>
}
