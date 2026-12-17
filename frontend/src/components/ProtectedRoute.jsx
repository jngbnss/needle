import { Navigate } from "react-router-dom";
import { useAuth } from "../contexts/AuthContext.jsx";
import Forbidden from "../pages/Forbidden.jsx";

function ProtectedRoute({ children,  allowedRoles }) {
    const { user, isChecking } = useAuth()

    if (isChecking) {
        return <p style={{ padding: '32px' }}>로딩 중...</p>
    }
    
    if (!user) {
        return <Navigate to="/login" replace />
    }

    if (allowedRoles && !allowedRoles.includes(user.role)) {
        return <Forbidden message={allowedRoles.length === 1 && allowedRoles[0] === 'ADMIN'
            ? '이 페이지는 관리자만 사용할 수 있습니다.' : undefined} />
    }
    
    return children
}

export default ProtectedRoute
