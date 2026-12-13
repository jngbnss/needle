import { request } from './client.js'
import { mockAskQuestion } from './mocks/chat.js'

// 개발 서버에서 .env에 VITE_CHAT_MOCK=true일 때만 가짜 응답 사용 (배포 빌드에서는 항상 꺼짐)
const USE_MOCK = import.meta.env.DEV && import.meta.env.VITE_CHAT_MOCK === 'true'

export async function askQuestion(question, { signal } = {}) {
    const data = USE_MOCK
        ? await mockAskQuestion(question, signal)
        : await request('/chat', { method: 'POST', body: { question }, signal, useServerErrorMessage: true })
    return toChatAnswer(data)
}

// 서버 응답 → 화면용 이름. 서버 필드 이름이 바뀌면 여기만 고치면 됨
export function toChatAnswer(data) {
    return {
        requestId: data.requestId,
        answer: data.answer,
        sources: (data.sources ?? []).map((source) => ({
            documentId: source.documentId,
            documentVersion: source.documentVersion,
            chunkOrder: source.chunkOrder,
            text: source.chunkText,
            location: source.sourceLocation,
        })),
    }
}
