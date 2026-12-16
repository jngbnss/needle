import { useEffect, useState } from "react";
import { Link, Navigate, useNavigate } from "react-router-dom";
import Button from "../components/Button.jsx";
import { signup, getSignupDepartments } from "../api/auth.js";
import { useAuth } from "../contexts/AuthContext.jsx";
import './Login.css'

const MIN_PASSWORD_LENGTH = 8

function validate({ name, email, password, passwordConfirm }) {
    if (!name || !email || !password || !passwordConfirm) {
        return '모든 항목을 입력해주세요.'
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
        return '이메일 형식이 올바르지 않습니다.'
    }
    if (password.length < MIN_PASSWORD_LENGTH) {
        return `비밀번호는 ${MIN_PASSWORD_LENGTH}자 이상이어야 합니다.`
    } 
    if (password !== passwordConfirm) {
        return '비밀번호가 일치하지 않습니다.'
    }
    return ''
}

function Signup() {
    const { user, isChecking } = useAuth()
    const navigate = useNavigate()

    const [form, setForm] = useState({ name: '', email: '', password: '', passwordConfirm: ''})
    const [error, setError] = useState('')
    const [isLoading, setIsLoading] = useState(false)
    const [departments, setDepartments] = useState([])
    const [departmentId, setDepartmentId] = useState('')
    const [departmentsStatus, setDepartmentsStatus] = useState('loading')
    const [reloadKey, setReloadKey] = useState(0)

    useEffect(() => {
        let ignore = false
        getSignupDepartments()
            .then((list) => {
                if (ignore) return
                setDepartments(list)
                setDepartmentsStatus('done')
            })
            .catch(() => {
                if (ignore) return
                setDepartmentsStatus('error')
            })
        return () => { ignore = true }
    }, [reloadKey])

    const handleChange = (e) => {
        setForm({ ...form, [e.target.id]: e.target.value })
    }

    const handleSubmit = async (e) => {
        e.preventDefault()
        if (isLoading) return
        
        const message = validate(form)
        if (message) {
            setError(message)
            return
        }
        if (!departmentId || !departments.some((department) => String(department.id) === departmentId)) {
            setError('소속 부서를 선택해주세요.')
            return
        }

        setIsLoading(true)
        setError('')

        try {
            await signup(form.name.trim(), form.email.trim(), form.password, Number(departmentId))
            navigate('/login', { replace: true, state: { signupEmail: form.email }})
        } catch (err) {
            setError(err.status === 409 ? '이미 가입된 이메일입니다.' : err.message)
        } finally {
            setIsLoading(false)
        }
    }

    if (!isChecking && user) {
        return <Navigate to="/" replace />
    }

    return (
        <main className="login-page">
            <form className="login-form" onSubmit={handleSubmit} noValidate>
                <h1>Needle 회원가입</h1>

                <label htmlFor="name">이름</label>
                <input id="name" type="text" value={form.name} onChange={handleChange} autoComplete="name" />

                <label htmlFor="email">이메일</label>
                <input id="email" type="email" value={form.email} onChange={handleChange} autoComplete="email"/>

                <label htmlFor="department">소속 부서</label>
                <select id="department" value={departmentId}
                    onChange={(e) => setDepartmentId(e.target.value)}
                    disabled={isLoading || departmentsStatus !== 'done'}>
                    <option value="">부서를 선택해주세요</option>
                    {departments.map((department) => (
                        <option key={department.id} value={department.id}>{department.name}</option>
                    ))}
                </select>
                {departmentsStatus === 'loading' && <p role="status">부서 목록을 불러오는 중입니다.</p>}
                {departmentsStatus === 'done' && departments.length === 0 && <p>가입 가능한 부서가 없습니다. 관리자에게 문의해주세요.</p>}
                {departmentsStatus === 'error' && <p role="alert">부서 목록을 불러오지 못했습니다.
                    <button type="button" onClick={() => { setDepartmentsStatus('loading'); setReloadKey((key) => key + 1) }}>다시 시도</button>
                </p>}

                <label htmlFor="password">비밀번호</label>
                <input 
                    id="password"
                    type="password"
                    value={form.password}
                    onChange={handleChange}
                    placeholder={`${MIN_PASSWORD_LENGTH}자 이상`}
                    autoComplete="new-password" 
                />

                <label htmlFor="passwordConfirm">비밀번호 확인</label>
                <input
                    id="passwordConfirm"
                    type="password"
                    value={form.passwordConfirm}
                    onChange={handleChange}
                    autoComplete="new-password"
                />

                {error && <p className="login-error" role="alert">{error}</p>}

                <Button 
                    type="submit"
                    label={isLoading ? '가입 중...' : '회원가입'}
                    disabled={isLoading}
                />

                <p className="login-link">
                    이미 계정이 있나요? <Link to="/login">로그인</Link>
                </p>
            </form>
        </main>
    )
}

export default Signup
