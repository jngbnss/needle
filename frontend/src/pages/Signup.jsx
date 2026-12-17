import { useState } from "react";
import { Link, Navigate, useNavigate } from "react-router-dom";
import Button from "../components/Button.jsx";
import { signup } from "../api/auth.js";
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
        setIsLoading(true)
        setError('')

        try {
            await signup(form.name.trim(), form.email.trim(), form.password)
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

                <p>부서는 관리자가 승인할 때 지정합니다. 부서 없이 가입 신청할 수 있습니다.</p>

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
