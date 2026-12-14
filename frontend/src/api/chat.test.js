import { describe, it, expect, vi, beforeEach } from 'vitest'
import { askQuestion, toChatAnswer } from './chat.js'
import { buildMockChatResponse, mockAskQuestion } from './mocks/chat.js'
import { request } from './client.js'

vi.mock('./client.js', () => ({ request: vi.fn() }))

const SERVER_RESPONSE = {
    requestId: 'req-1',
    answer: '식대는 근무일 하루 12,345원입니다.',
    sources: [
        {
            documentId: 7,
            documentVersion: 1,
            chunkOrder: 0,
            chunkText: '식대는 근무일 하루 12,345원 지급합니다.',
            sourceLocation: 'benefits.txt:chars[0:32]',
        },
    ],
}

describe('toChatAnswer', () => {
    it('서버 응답을 화면용 이름으로 바꾼다', () => {
        expect(toChatAnswer(SERVER_RESPONSE)).toEqual({
            requestId: 'req-1',
            answer: '식대는 근무일 하루 12,345원입니다.',
            sources: [
                {
                    documentId: 7,
                    documentVersion: 1,
                    chunkOrder: 0,
                    text: '식대는 근무일 하루 12,345원 지급합니다.',
                    location: 'benefits.txt:chars[0:32]',
                },
            ],
        })
    })

    it('sources가 비어 있거나 없으면 빈 배열로 둔다', () => {
        expect(toChatAnswer({ ...SERVER_RESPONSE, sources: [] }).sources).toEqual([])
        expect(toChatAnswer({ requestId: 'req-1', answer: '답' }).sources).toEqual([])
    })
})

describe('askQuestion', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    it('질문만 담아 /chat으로 보내고 취소 신호를 넘긴다', async () => {
        request.mockResolvedValue(SERVER_RESPONSE)
        const controller = new AbortController()

        const result = await askQuestion('식대는?', { signal: controller.signal })

        expect(request).toHaveBeenCalledWith('/chat', {
            method: 'POST',
            body: { question: '식대는?' },
            signal: controller.signal,
            useServerErrorMessage: true,
        })
        expect(result.sources[0].text).toBe('식대는 근무일 하루 12,345원 지급합니다.')
    })

    it('서버 에러는 그대로 넘긴다', async () => {
        const error = Object.assign(new Error('잠시 후 다시 질문해주세요.'), { status: 429 })
        request.mockRejectedValue(error)

        await expect(askQuestion('식대는?')).rejects.toBe(error)
    })
})

describe('가짜 채팅 응답', () => {
    it('키워드에 맞는 답변과 출처를 준다', () => {
        const response = buildMockChatResponse('식대는 얼마인가요?')

        expect(response.answer).toContain('식대')
        expect(response.sources).toHaveLength(1)
    })

    it('모르는 질문은 근거 없음 답변과 빈 출처를 준다', () => {
        const response = buildMockChatResponse('주차는 어디에 하나요?')

        expect(response.answer).toBe('찾은 문서에서 답변할 근거를 확인할 수 없습니다.')
        expect(response.sources).toEqual([])
    })

    it('취소하면 AbortError로 끝난다', async () => {
        const controller = new AbortController()
        const promise = mockAskQuestion('식대는?', controller.signal, 10_000)

        controller.abort()

        await expect(promise).rejects.toMatchObject({ name: 'AbortError' })
    })

    it('이미 취소된 신호면 바로 AbortError로 끝난다', async () => {
        const controller = new AbortController()
        controller.abort()

        await expect(mockAskQuestion('식대는?', controller.signal)).rejects.toMatchObject({ name: 'AbortError' })
    })
})
