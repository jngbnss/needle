import { Link } from 'react-router-dom'

function Forbidden({ message = '이 페이지는 매니저 또는 관리자만 사용할 수 있습니다.' }) {
    return(
        <section role="alert">
            <h1>접근 권한이 없습니다</h1>
            <p>{message}</p>
            <Link to="/">홈으로 돌아가기</Link>
        </section>
    )
}

export default Forbidden
