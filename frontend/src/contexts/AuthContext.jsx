import { createContext, useContext, useState, useEffect } from "react";
import { login as loginApi, logout as logoutApi, getMe } from "../api/auth.js";
import { setUnauthorizedHandler } from "../api/client.js";

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
    const [user, setUser] = useState(null)
    const [isChecking, setIsChecking] = useState(true)
    // 작업 중 세션이 만료돼서 로그아웃됐는지 (로그인 화면에서 안내용)
    const [sessionExpired, setSessionExpired] = useState(false)

    useEffect(() => {
        getMe()
        .then((me) => setUser(me))
        .catch(() => setUser(null))
        .finally(() => setIsChecking(false))
    }, [])

    // 어떤 API든 401이 오면 실행됨 → 사용자 정보를 비우면 ProtectedRoute가 로그인 화면으로 보냄
    useEffect(() => {
        setUnauthorizedHandler(() => {
            setUser(null)
            setSessionExpired(true)
        })
        // 이 컴포넌트가 사라지면 등록 해제
        return () => setUnauthorizedHandler(null)
    }, [])

    const login = async (email, password) => {
        const loggedInUser = await loginApi(email, password)
        setSessionExpired(false)
        setUser(loggedInUser)
    }

    const logout = async () => {
        try {
            await logoutApi()
        } catch (err) {
            console.error('로그아웃 요청 실패:', err)
            return false
        }
        setSessionExpired(false)
        setUser(null)
        return true
    }

    return (
        <AuthContext.Provider value={{ user, isChecking, sessionExpired, login, logout }}>
            {children}
        </AuthContext.Provider>
    )
}

export function useAuth() {
    return useContext(AuthContext)
}
