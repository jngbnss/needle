import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  // 백엔드 채팅 API 구현 전, 로컬에서만 /api/chat을 AI 개발용 API로 보냄 (예: http://127.0.0.1:8000)
  const chatDevTarget = env.CHAT_DEV_TARGET

  return {
    plugins: [react()],
    server: {
      // 개발 서버(localhost:5173)로 들어온 /api 요청을 백엔드(localhost:8080)로 대신 전달합니다.
      // 브라우저 입장에서는 같은 주소로 요청하는 것이라 CORS 에러가 나지 않습니다.
      // 예: fetch('/api/users')  →  http://localhost:8080/api/users
      // 먼저 적은 규칙이 우선이라 채팅 규칙을 /api보다 위에 둠
      proxy: {
        ...(chatDevTarget && {
          '^/api/chat$': {
            target: chatDevTarget,
            changeOrigin: true,
            rewrite: () => '/api/v1/chat/dev',
          },
        }),
        '/api': {
          target: 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
    // 테스트 설정 (npm test 할 때만 사용)
    test: {
      environment: 'jsdom', // 브라우저 대신 가짜 화면(jsdom)에서 실행
      globals: true, // 테스트가 끝날 때마다 화면을 자동으로 정리
      setupFiles: './src/setupTests.js',
    },
  }
})
