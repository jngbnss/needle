import { useState } from "react";
import Button from "../components/Button.jsx";
import './Login.css'
import { Link, Navigate, useLocation, useNavigate } from "react-router-dom";
import { useAuth } from "../contexts/AuthContext.jsx"

// 이메일, 비밀번호, 에러메세지, 로그인 요청 중인지
function Login() {
    const { login, user, isChecking, sessionExpired } = useAuth()
    const navigate = useNavigate()
    const location = useLocation()
    const signupEmail = location.state?.signupEmail
    const [email, setEmail] = useState(signupEmail || '')
    const [password, setPassword] = useState('')
    const [error, setError] = useState('')
    const [isLoading, setIsLoading] = useState(false)

    // 로그인 버튼을 누르면 실행(= form 제출시)
    const handleSubmit = async (e) => {
        e.preventDefault()
        // form 제출시 페이지 새로고침(기본동작) 막음

        if (!email || !password) {
            setError('이메일과 비밀번호를 모두 입력해주세요')
            return 
        }

        setIsLoading(true)
        setError('')

        try {
            await login(email, password)
            navigate('/')
        } catch (err) {
            setError(err.message)
        } finally {
            setIsLoading(false)
        }
    }

    if (!isChecking && user) {
        return <Navigate to="/" replace />
    }
    
    return (
        <main className="login-page">
            <form className="login-form" onSubmit={handleSubmit}>
                <h1>Needle 로그인</h1>
                {signupEmail && <p className="login-success">가입 신청이 접수되었습니다. 관리자 승인 후 로그인해주세요.</p>}
                {sessionExpired && (
                    <p className="login-error" role="alert">세션이 만료되었습니다. 다시 로그인해주세요.</p>
                )}

                <label htmlFor="email">이메일</label>
                <input 
                    id="email"
                    type="email"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="test@needle.com"
                    autoComplete="email" 
                />

                <label htmlFor="password">비밀번호</label>
                <input 
                    id="password"
                    type="password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="current-password" 
                />

                {/* 에러에 글자가 있을때만 <p>가 화면에 나옴 */}
                {error && <p className="login-error">{error}</p>}

                <Button
                    type="submit"
                    label={isLoading ? '로그인 중...' : '로그인'}
                    disabled={isLoading}
                />
                <p className="login-link">
                    계정이 없나요? <Link to="/signup">회원가입</Link>
                </p>
            </form>
        </main>
    )
}

export default Login
