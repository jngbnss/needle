import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, act, fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import Chat, { CHAT_TIMEOUT_MS } from './Chat.jsx'
import { askQuestion } from '../api/chat.js'

vi.mock('../api/chat.js', () => ({ askQuestion: vi.fn() }))

const ANSWER = {
    requestId: 'req-1',
    answer: '식대는 근무일 하루 12,000원입니다.',
    sources: [
        { documentId: 1, documentVersion: 2, chunkOrder: 0, text: '식대는 하루 12,000원을 지급합니다.', location: 'benefits.txt:chars[0:20]' },
    ],
}

// 취소되기 전까지 끝나지 않는 요청 (실제 fetch처럼 취소되면 AbortError)
function pendingUntilAbort() {
    askQuestion.mockImplementation(
        (_, { signal }) =>
            new Promise((_resolve, reject) => {
                signal.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))
            })
    )
}

// 테스트가 직접 끝낼 수 있는 요청
function controllableRequest() {
    const handle = {}
    askQuestion.mockImplementation(
        () =>
            new Promise((resolve, reject) => {
                handle.resolve = resolve
                handle.reject = reject
            })
    )
    return handle
}

const textarea = () => screen.getByLabelText('질문')

async function ask(user, text) {
    await user.type(textarea(), text)
    await user.click(screen.getByRole('button', { name: '보내기' }))
}

describe('AI 질문 화면', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    describe('입력 검증', () => {
        it('빈 질문은 보내지 않고 안내한다', async () => {
            const user = userEvent.setup()
            render(<Chat />)

            await user.click(screen.getByRole('button', { name: '보내기' }))

            expect(screen.getByRole('alert')).toHaveTextContent('질문을 입력해주세요.')
            expect(askQuestion).not.toHaveBeenCalled()
        })

        it('2,000자를 넘으면 글자 수를 강조하고 보내지 않는다', async () => {
            const user = userEvent.setup()
            render(<Chat />)

            await user.click(textarea())
            await user.paste('가'.repeat(2001))
            await user.click(screen.getByRole('button', { name: '보내기' }))

            expect(screen.getByText('2001 / 2000')).toHaveClass('over')
            expect(screen.getByRole('alert')).toHaveTextContent('질문은 2000자 이하로 입력해주세요.')
            expect(askQuestion).not.toHaveBeenCalled()
        })

        it('글자 수는 앞뒤 공백을 빼고 센다', async () => {
            const user = userEvent.setup()
            render(<Chat />)

            await user.type(textarea(), '  식대  ')

            expect(screen.getByText('2 / 2000')).toBeInTheDocument()
        })

        it('앞뒤 공백을 빼면 2,000자인 질문은 강조하지 않고 보낼 수 있다', async () => {
            askQuestion.mockResolvedValue(ANSWER)
            const user = userEvent.setup()
            render(<Chat />)

            await user.click(textarea())
            await user.paste(`  ${'가'.repeat(2000)}  `)
            expect(screen.getByText('2000 / 2000')).not.toHaveClass('over')

            await user.click(screen.getByRole('button', { name: '보내기' }))
            expect(askQuestion).toHaveBeenCalledWith('가'.repeat(2000), { signal: expect.any(AbortSignal) })
        })

        it('예시 질문을 누르면 입력칸에 채운다', async () => {
            const user = userEvent.setup()
            render(<Chat />)

            await user.click(screen.getByRole('button', { name: '근무일 하루 식대는 얼마인가요?' }))

            expect(textarea()).toHaveValue('근무일 하루 식대는 얼마인가요?')
            expect(askQuestion).not.toHaveBeenCalled()
        })
    })

    describe('답변 표시', () => {
        it('앞뒤 공백을 뺀 질문을 보내고 답변과 참고 후보를 보여준다', async () => {
            askQuestion.mockResolvedValue(ANSWER)
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '  식대는?  ')

            expect(askQuestion).toHaveBeenCalledWith('식대는?', { signal: expect.any(AbortSignal) })
            expect(await screen.findByText('식대는 근무일 하루 12,000원입니다.')).toBeInTheDocument()
            expect(screen.getByText('Q. 식대는?')).toBeInTheDocument()
            expect(screen.getByText('문서 #1 · v2 · benefits.txt:chars[0:20]')).toBeInTheDocument()
            expect(screen.getByText('식대는 하루 12,000원을 지급합니다.')).toBeInTheDocument()
            expect(textarea()).toHaveValue('')
        })

        it('참고 후보가 없어도 오류가 아니라 안내로 보여준다', async () => {
            askQuestion.mockResolvedValue({
                requestId: 'req-2',
                answer: '찾은 문서에서 답변할 근거를 확인할 수 없습니다.',
                sources: [],
            })
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '주차는?')

            expect(await screen.findByText('참고한 문서 후보가 없습니다.')).toBeInTheDocument()
            expect(screen.queryByRole('alert')).not.toBeInTheDocument()
        })

        it('답변 안의 HTML은 실행하지 않고 글자로 보여준다', async () => {
            const html = '<img src=x onerror="alert(1)">'
            askQuestion.mockResolvedValue({ requestId: 'req-3', answer: html, sources: [] })
            const user = userEvent.setup()
            const { container } = render(<Chat />)

            await ask(user, 'HTML?')

            expect(await screen.findByText(html)).toBeInTheDocument()
            expect(container.querySelector('img')).toBeNull()
        })

        it('답변을 기다리는 동안 새로 입력한 질문은 답변이 와도 지우지 않는다', async () => {
            const pending = controllableRequest()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            await user.clear(textarea())
            await user.type(textarea(), '휴가는?')
            await act(async () => pending.resolve(ANSWER))

            expect(await screen.findByText('식대는 근무일 하루 12,000원입니다.')).toBeInTheDocument()
            expect(textarea()).toHaveValue('휴가는?')
        })
    })

    describe('전송 중', () => {
        it('로딩 안내와 취소 버튼을 보여주고 예시 질문을 막는다', async () => {
            pendingUntilAbort()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')

            expect(screen.getByRole('status')).toHaveTextContent('답변을 만드는 중입니다')
            expect(screen.getByRole('button', { name: '취소' })).toBeInTheDocument()
            expect(screen.queryByRole('button', { name: '보내기' })).not.toBeInTheDocument()
            expect(screen.getByRole('button', { name: '근무일 하루 식대는 얼마인가요?' })).toBeDisabled()
        })

        it('전송 중 Enter를 다시 눌러도 한 번만 요청한다', async () => {
            pendingUntilAbort()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            await user.type(textarea(), '{Enter}{Enter}')

            expect(askQuestion).toHaveBeenCalledTimes(1)
        })
    })

    describe('키보드', () => {
        it('Enter로 보낸다', async () => {
            askQuestion.mockResolvedValue(ANSWER)
            const user = userEvent.setup()
            render(<Chat />)

            await user.type(textarea(), '식대는?{Enter}')

            expect(askQuestion).toHaveBeenCalledTimes(1)
        })

        it('Shift+Enter는 줄바꿈만 하고 보내지 않는다', async () => {
            const user = userEvent.setup()
            render(<Chat />)

            await user.type(textarea(), '식대는{Shift>}{Enter}{/Shift}얼마?')

            expect(textarea()).toHaveValue('식대는\n얼마?')
            expect(askQuestion).not.toHaveBeenCalled()
        })

        it('한글 조합 중 Enter는 보내지 않는다', () => {
            render(<Chat />)
            fireEvent.change(textarea(), { target: { value: '식대' } })

            fireEvent.keyDown(textarea(), { key: 'Enter', isComposing: true })

            expect(askQuestion).not.toHaveBeenCalled()
        })

        it('전송 중 Esc로 취소한다', async () => {
            pendingUntilAbort()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            await user.type(textarea(), '{Escape}')

            expect(screen.getByText('질문을 취소했습니다.')).toBeInTheDocument()
        })
    })

    describe('취소', () => {
        it('취소하면 요청을 중단하고 다시 질문할 수 있다', async () => {
            pendingUntilAbort()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            const { signal } = askQuestion.mock.calls[0][1]
            await user.click(screen.getByRole('button', { name: '취소' }))

            expect(signal.aborted).toBe(true)
            expect(screen.getByText('질문을 취소했습니다.')).toBeInTheDocument()
            expect(screen.queryByRole('alert')).not.toBeInTheDocument()

            askQuestion.mockResolvedValue(ANSWER)
            await user.click(screen.getByRole('button', { name: '다시 질문하기' }))

            expect(askQuestion).toHaveBeenLastCalledWith('식대는?', { signal: expect.any(AbortSignal) })
            expect(await screen.findByText('식대는 근무일 하루 12,000원입니다.')).toBeInTheDocument()
        })

        it('취소한 뒤 늦게 도착한 응답은 화면에 보여주지 않는다', async () => {
            const pending = controllableRequest()
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            await user.click(screen.getByRole('button', { name: '취소' }))
            await act(async () => pending.resolve(ANSWER))

            expect(screen.queryByText('식대는 근무일 하루 12,000원입니다.')).not.toBeInTheDocument()
            expect(screen.getByText('질문을 취소했습니다.')).toBeInTheDocument()
        })

         it('A를 취소하고 B를 보낸 뒤 A의 응답이 늦게 와도 B의 로딩과 답변이 유지된다', async () => {
            // 요청마다 따로 끝낼 수 있게 resolve를 순서대로 모아둠 (requests[0] = A, requests[1] = B)
            const requests = []
            askQuestion.mockImplementation(() => new Promise((resolve) => requests.push({ resolve })))
            const leaveAnswer = { requestId: 'req-b', answer: '휴가는 3일 전까지 신청합니다.', sources: [] }
            const user = userEvent.setup()
            render(<Chat />)

            // A 보내고 취소 → B 보내기
            await ask(user, '식대는?')
            await user.click(screen.getByRole('button', { name: '취소' }))
            await user.clear(textarea())
            await ask(user, '휴가는?')
            expect(askQuestion).toHaveBeenCalledTimes(2)

            // A의 응답이 늦게 도착 → 무시되고 B는 계속 로딩 중
            await act(async () => requests[0].resolve(ANSWER))

            expect(screen.queryByText('식대는 근무일 하루 12,000원입니다.')).not.toBeInTheDocument()
            expect(screen.getByRole('status')).toHaveTextContent('답변을 만드는 중입니다')
            expect(screen.getByRole('button', { name: '취소' })).toBeInTheDocument()

            // B의 응답 도착 → B의 답변만 보임
            await act(async () => requests[1].resolve(leaveAnswer))

            expect(await screen.findByText('휴가는 3일 전까지 신청합니다.')).toBeInTheDocument()
            expect(screen.getByText('Q. 휴가는?')).toBeInTheDocument()
            expect(screen.queryByText('식대는 근무일 하루 12,000원입니다.')).not.toBeInTheDocument()
         })

        it('화면을 떠나면 요청을 중단한다', async () => {
            pendingUntilAbort()
            const user = userEvent.setup()
            const { unmount } = render(<Chat />)

            await ask(user, '식대는?')
            const { signal } = askQuestion.mock.calls[0][1]
            unmount()

            expect(signal.aborted).toBe(true)
        })
    })

    describe('오류', () => {
        it('오류 메시지와 요청 ID를 보여주고 자동으로 다시 보내지 않는다', async () => {
            askQuestion.mockRejectedValue(
                Object.assign(new Error('답변 모델에 연결할 수 없습니다.'), { status: 503, requestId: 'req-9' })
            )
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')

            const alert = await screen.findByRole('alert')
            expect(alert).toHaveTextContent('답변 모델에 연결할 수 없습니다.')
            expect(alert).toHaveTextContent('요청 ID: req-9')
            expect(askQuestion).toHaveBeenCalledTimes(1)
        })

        it('다시 시도를 누르면 같은 질문을 다시 보낸다', async () => {
            askQuestion.mockRejectedValueOnce(Object.assign(new Error('잠시 후 다시 질문해주세요.'), { status: 429 }))
            askQuestion.mockResolvedValueOnce(ANSWER)
            const user = userEvent.setup()
            render(<Chat />)

            await ask(user, '식대는?')
            await user.click(await screen.findByRole('button', { name: '다시 시도' }))

            expect(askQuestion).toHaveBeenCalledTimes(2)
            expect(askQuestion).toHaveBeenLastCalledWith('식대는?', { signal: expect.any(AbortSignal) })
            expect(await screen.findByText('식대는 근무일 하루 12,000원입니다.')).toBeInTheDocument()
        })

        describe('시간 초과', () => {
            beforeEach(() => {
                vi.useFakeTimers({ shouldAdvanceTime: true })
            })

            afterEach(() => {
                vi.useRealTimers()
            })

            it('제한 시간이 지나면 요청을 중단하고 취소와 다른 안내를 보여준다', async () => {
                pendingUntilAbort()
                const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
                render(<Chat />)

                await ask(user, '식대는?')
                const { signal } = askQuestion.mock.calls[0][1]
                await act(async () => vi.advanceTimersByTime(CHAT_TIMEOUT_MS))

                expect(signal.aborted).toBe(true)
                expect(screen.getByRole('alert')).toHaveTextContent('응답 시간이 초과되었습니다.')
                expect(screen.queryByText('질문을 취소했습니다.')).not.toBeInTheDocument()
            })
        })
    })
})
