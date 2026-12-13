const NO_EVIDENCE_ANSWER = '찾은 문서에서 답변할 근거를 확인할 수 없습니다.'

const SAMPLES = [
    {
        keyword: '식대',
        answer: '식대는 근무일 하루 12,000원입니다.',
        sources: [
            {
                documentId: 1,
                documentVersion: 1,
                chunkOrder: 0,
                chunkText: '식대는 근무일 하루 12,000원을 지급합니다.',
                sourceLocation: 'benefits.txt:chars[0:24]',
            },
        ],
    },
    {
        keyword: '휴가',
        answer: '휴가는 사용 3일 전까지 그룹웨어에서 신청하고 팀장 승인을 받아야 합니다.',
        sources: [
            {
                documentId: 2,
                documentVersion: 2,
                chunkOrder: 3,
                chunkText: '휴가는 사용 3일 전까지 그룹웨어로 신청하며, 팀장 승인 후 확정됩니다.',
                sourceLocation: 'leave-policy.txt:chars[120:160]',
            },
        ],
    },
]

export function buildMockChatResponse(question) {
    const sample = SAMPLES.find(({ keyword }) => question.includes(keyword))
    return {
        requestId: `mock-${Date.now()}`,
        answer: sample?.answer ?? NO_EVIDENCE_ANSWER,
        sources: sample?.sources ?? [],
    }
}

export function mockAskQuestion(question, signal, delayMs = 1200) {
    return new Promise((resolve, reject) => {
        const abortError = () => new DOMException('aborted', 'AbortError')
        if (signal?.aborted) {
            reject(abortError())
            return
        }

        const timer = setTimeout(() => resolve(buildMockChatResponse(question)), delayMs)
        signal?.addEventListener(
            'abort',
            () => {
                clearTimeout(timer)
                reject(abortError())
            },
            { once: true }
        )
    })
}
