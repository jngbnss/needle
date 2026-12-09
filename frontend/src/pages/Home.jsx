import { useNavigate } from 'react-router-dom'
import Button from '../components/Button.jsx'
import { useAuth } from '../contexts/AuthContext.jsx'


function Home() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()

  const handleLogout = async () => {
    await logout()
    navigate('/login')
  }

  return (
    <main style={{ padding: '32px' }}>
      <h1>Needle</h1>
      <p>{user.name}님, 환영합니다!</p>
      <Button label="로그아웃" onClick={handleLogout}/>
    </main>
  )
}

export default Home
