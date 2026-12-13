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
        return <Forbidden />
    }
    
    return children
}

export default ProtectedRoute
