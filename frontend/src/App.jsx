import { Routes, Route, Navigate } from 'react-router-dom'
import Home from './pages/Home.jsx'
import Approvals from './pages/Approvals.jsx'
import Signup from './pages/Signup.jsx'
import Login from './pages/Login.jsx'
import Documents from './pages/Documents.jsx'
import DocumentUpload from './pages/DocumentUpload.jsx'
import DocumentDetail from './pages/DocumentDetail.jsx'
import Chat from './pages/Chat.jsx'
import ProtectedRoute from './components/ProtectedRoute.jsx'
import Layout from './components/Layout.jsx'
import { MANAGE_ROLES } from './utils/roles.js'

function App() {
  return (
    <Routes>
      {/* 로그인 없이 접근 가능 */}
      <Route path="/login" element={<Login />} />
      <Route path="/signup" element={<Signup />} />

      {/* 로그인해야 접근 가능: Layout(헤더) 안에 표시됨 */}
      <Route
        element={
          <ProtectedRoute>
            <Layout />
          </ProtectedRoute>
        }
      >
        <Route path="/" element={<Home />} />
        <Route path="/documents" element={<Documents />} />
        <Route path="/documents/:id" element={<DocumentDetail />} />
        <Route path="/chat" element={<Chat />} />
        <Route path="/admin/approvals" element={
          <ProtectedRoute allowedRoles={['ADMIN']}><Approvals /></ProtectedRoute>
        } />
        {/* 매니저, 관리자만 들어올 수 있음(직원은 권한없음 화면) */}
        <Route 
          path="/documents/new"
          element={
            <ProtectedRoute allowedRoles={MANAGE_ROLES}>
              <DocumentUpload />
            </ProtectedRoute>
          }
        />
      </Route>

      {/* 없는 주소는 홈 */}
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}

export default App
