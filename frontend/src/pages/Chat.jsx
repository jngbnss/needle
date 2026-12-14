import { useEffect, useRef, useState } from 'react'
import { askQuestion } from '../api/chat.js'
import { countCodePoints, validateQuestion, MAX_QUESTION_LENGTH, normalizeQuestion } from '../utils/question.js'
import './Chat.css'

export const CHAT_TIMEOUT_MS = 900_000

const SAMPLE_QUESTIONS = ['근무일 하루 식대는 얼마인가요?', '휴가는 어떻게 신청하나요?']

function Chat() {
    const [question, setQuestion] = useState('')
    const [inputError, setInputError] = useState('')
    const [status, setStatus] = useState('idle') // idle | loading | done | error | cancelled
    const [result, setResult] = useState(null)
    const [error, setError] = useState(null)
    const [lastQuestion, setLastQuestion] = useState('')
    const controllerRef = useRef(null)

    // 화면을 떠나면 요청 중단
    useEffect(() => {
        return () => {
            controllerRef.current?.abort()
            controllerRef.current = null
        }
    }, [])

    const isLoading = status === 'loading'

    const send = async (text) => {
        if (controllerRef.current) return

        const { value, error: validationError } = validateQuestion(text)
        if (validationError) {
            setInputError(validationError)
            return
        }

        const controller = new AbortController()
        controllerRef.current = controller
        const timer = setTimeout(() => controller.abort(), CHAT_TIMEOUT_MS)

        setInputError('')
        setError(null)
        setResult(null)
        setLastQuestion(value)
        setStatus('loading')

        try {
            const answer = await askQuestion(value, { signal: controller.signal })
            // 취소된 요청의 늦은 응답은 무시
            if (controllerRef.current !== controller) return
            setResult({ question: value, ...answer })
            // 기다리는 동안 새로 입력한 질문은 유지
            setQuestion((current) => (normalizeQuestion(current) === value ? '' : current))
            setStatus('done')
        } catch (err) {
            if (controllerRef.current !== controller) return
            // 사용자 취소는 cancel()에서 처리하므로 여기 오는 AbortError는 시간 초과
            setError(
                err.name === 'AbortError'
                    ? { message: '응답 시간이 초과되었습니다. 잠시 후 다시 시도해주세요.' }
                    : { message: err.message, requestId: err.requestId }
            )
            setStatus('error')
        } finally {
            clearTimeout(timer)
            if (controllerRef.current === controller) controllerRef.current = null
        }
    }

    const cancel = () => {
        const controller = controllerRef.current
        if (!controller) return
        controllerRef.current = null
        controller.abort()
        setStatus('cancelled')
    }

    const handleSubmit = (e) => {
        e.preventDefault()
        send(question)
    }

    const handleKeyDown = (e) => {
        // 한글 조합 중 Enter는 무시 (중복 전송 방지)
        if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
            e.preventDefault()
            send(question)
        }
        if (e.key === 'Escape' && isLoading) {
            cancel()
        }
    }

    const length = countCodePoints(normalizeQuestion(question))

    return (
        <section className="chat">
            <h1>AI에게 질문하기</h1>
            <p className="chat-help">사내 문서를 바탕으로 답변합니다. 답변은 참고용이며 원문을 확인해주세요.</p>

            <div className="chat-samples" aria-label="예시 질문">
                {SAMPLE_QUESTIONS.map((sample) => (
                    <button key={sample} type="button" onClick={() => setQuestion(sample)} disabled={isLoading}>
                        {sample}
                    </button>
                ))}
            </div>

            <form className="chat-form" onSubmit={handleSubmit}>
                <label htmlFor="chat-question">질문</label>
                <textarea
                    id="chat-question"
                    value={question}
                    onChange={(e) => setQuestion(e.target.value)}
                    onKeyDown={handleKeyDown}
                    placeholder="궁금한 내용을 입력하세요. (Enter 전송, Shift+Enter 줄바꿈)"
                    rows={3}
                    aria-invalid={Boolean(inputError)}
                    aria-describedby="chat-question-count"
                />
                <div className="chat-form-footer">
                    <span
                        id="chat-question-count"
                        className={length > MAX_QUESTION_LENGTH ? 'chat-count over' : 'chat-count'}
                    >
                        {length} / {MAX_QUESTION_LENGTH}
                    </span>
                    {isLoading ? (
                        <button type="button" onClick={cancel}>취소</button>
                    ) : (
                        <button type="submit">보내기</button>
                    )}
                </div>
                {inputError && <p className="chat-error" role="alert">{inputError}</p>}
            </form>

            {isLoading && (
                <p className="chat-status" role="status">
                    답변을 만드는 중입니다. 첫 질문은 모델 준비로 몇 분 걸릴 수 있어요. (Esc로 취소)
                </p>
            )}

            {status === 'cancelled' && (
                <div className="chat-status" role="status">
                    <p>질문을 취소했습니다.</p>
                    <button type="button" onClick={() => send(lastQuestion)}>다시 질문하기</button>
                </div>
            )}

            {status === 'error' && error && (
                <div className="chat-error-box" role="alert">
                    <p>{error.message}</p>
                    {error.requestId && <p className="chat-request-id">요청 ID: {error.requestId}</p>}
                    <button type="button" onClick={() => send(lastQuestion)}>다시 시도</button>
                </div>
            )}

            {status === 'done' && result && <ChatAnswer result={result} />}
        </section>
    )
}

function ChatAnswer({ result }) {
    return (
        <article className="chat-answer" aria-label="답변">
            <p className="chat-asked">Q. {result.question}</p>
            <p className="chat-answer-text">{result.answer}</p>

            <h2>참고한 문서 후보</h2>
            <p className="chat-help">AI에게 제공된 참고 후보이며, 답변의 모든 내용을 검증한 출처는 아닙니다.</p>
            {result.sources.length === 0 ? (
                <p>참고한 문서 후보가 없습니다.</p>
            ) : (
                <ul className="chat-sources">
                    {result.sources.map((source) => (
                        <li key={`${source.documentId}-${source.documentVersion}-${source.chunkOrder}`}>
                            <p className="chat-source-meta">
                                문서 #{source.documentId} · v{source.documentVersion} · {source.location}
                            </p>
                            <blockquote>{source.text}</blockquote>
                        </li>
                    ))}
                </ul>
            )}
        </article>
    )
}

export default Chat
