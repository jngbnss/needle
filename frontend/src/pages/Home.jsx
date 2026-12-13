import { useAuth } from '../contexts/AuthContext.jsx'

function Home() {
    const { user } = useAuth()

    return (
        <section>
            <h1>{user.name}님, 환영합니다!</h1>
            <p>오늘 할 일이 여기에 표시됩니다.</p>
        </section>
    )
}

export default Home
