import { Navigate } from "react-router-dom";
import { useAuth } from "../contexts/AuthContext.jsx";

function ProtectedRoute({ children }) {
    const { user, isChecking } = useAuth()

    if (isChecking) {
        return <p style={{ padding: '32px' }}>로딩 중...</p>
    }
    
    if (!user) {
        return <Navigate to="/login" replace />
    }

    return children
}

export default ProtectedRoute
