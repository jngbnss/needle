import { createContext, useContext, useState, useEffect } from "react";
import { login as loginApi, logout as logoutApi, getMe } from "../api/auth.js";

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
    const [user, setUser] = useState(null)
    const [isChecking, setIsChecking] = useState(true)

    useEffect(() => {
        getMe()
        .then((me) => setUser(me))
        .catch(() => setUser(null))
        .finally(() => setIsChecking(false))
    }, [])

    const login = async (email, password) => {
        const loggedInUser = await loginApi(email, password)
        setUser(loggedInUser)
    }

    const logout = async () => {
        try {
            await logoutApi()
        } catch (err) {
            console.error('로그아웃 요청 실패:', err)
        }
        setUser(null)
    }

    return (
        <AuthContext.Provider value={{ user, isChecking, login, logout }}>
            {children}
        </AuthContext.Provider>
    )
}

export function useAuth() {
    return useContext(AuthContext)
}
