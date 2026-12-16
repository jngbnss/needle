import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { request, setUnauthorizedHandler, ApiError } from './client.js'

const NETWORK_MESSAGE = '서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.'
const SERVER_MESSAGE = '서버에 문제가 발생했습니다. 잠시 후 다시 시도해주세요.'

// 실제 서버 대신 fetch를 가짜로 바꿔서 원하는 응답을 돌려줌
const fetchMock = vi.fn()
const csrfFetchMock = vi.fn()

function respond(status, body = '', contentType = 'text/plain') {
    fetchMock.mockResolvedValue(
        new Response(status === 204 ? null : body, { status, headers: { 'Content-Type': contentType } })
    )
}

function respondJson(status, data) {
    respond(status, JSON.stringify(data), 'application/json')
}

// request가 던진 에러를 꺼냄 (에러가 안 나면 테스트 실패)
async function catchError(promise) {
    try {
        await promise
    } catch (err) {
        return err
    }
    throw new Error('에러가 발생해야 하는데 성공했습니다.')
}

describe('request', () => {
    beforeEach(() => {
        fetchMock.mockReset()
        csrfFetchMock.mockReset()
        csrfFetchMock.mockImplementation(() => Promise.resolve(new Response(
            JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'test-csrf-token' }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
        )))
        vi.stubGlobal('fetch', (url, options) => {
            if (url === '/api/auth/csrf') return csrfFetchMock(url, options)
            return fetchMock(url, options)
        })
    })

    afterEach(() => {
        vi.unstubAllGlobals()
        setUnauthorizedHandler(null)
    })

    describe('성공 응답', () => {
        it('POST 전에 CSRF 토큰을 조회하고 쿠키와 함께 전송한다', async () => {
            respondJson(200, {})
            await request('/auth/login', { method: 'POST', body: {} })
            expect(csrfFetchMock).toHaveBeenCalledTimes(1)
            expect(csrfFetchMock.mock.calls[0][1].credentials).toBe('include')
            expect(fetchMock.mock.calls[0][1].headers['X-CSRF-TOKEN']).toBe('test-csrf-token')
            expect(fetchMock.mock.calls[0][1].credentials).toBe('include')
        })

        it('GET 요청은 CSRF 토큰을 별도로 조회하지 않는다', async () => {
            respondJson(200, {})
            await request('/auth/me')
            expect(csrfFetchMock).not.toHaveBeenCalled()
        })

        it('CSRF 조회 실패 시 변경 요청을 전송하지 않는다', async () => {
            csrfFetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
            const error = await catchError(request('/documents', { method: 'POST' }))
            expect(error.status).toBe(0)
            expect(fetchMock).not.toHaveBeenCalled()
        })

        it('CSRF 응답 형식이 틀리면 변경 요청을 전송하지 않는다', async () => {
            csrfFetchMock.mockResolvedValue(new Response('{}', {
                status: 200, headers: { 'Content-Type': 'application/json' },
            }))
            const error = await catchError(request('/documents', { method: 'POST' }))
            expect(error.status).toBe(502)
            expect(fetchMock).not.toHaveBeenCalled()
        })

        it('변경 요청마다 새 토큰을 조회하고 403에 자동 재전송하지 않는다', async () => {
            respond(403)
            await catchError(request('/documents', { method: 'POST' }))
            await catchError(request('/documents', { method: 'POST' }))
            expect(csrfFetchMock).toHaveBeenCalledTimes(2)
            expect(fetchMock).toHaveBeenCalledTimes(2)
        })

        it('CSRF 조회에도 취소 신호를 전달한다', async () => {
            respondJson(200, {})
            const controller = new AbortController()
            await request('/chat', { method: 'POST', signal: controller.signal })
            expect(csrfFetchMock.mock.calls[0][1].signal).toBe(controller.signal)
        })
        it('JSON 응답은 객체로 돌려준다', async () => {
            respondJson(200, { name: '강다영' })

            await expect(request('/auth/me')).resolves.toEqual({ name: '강다영' })
        })

        it('204 응답은 null을 돌려준다', async () => {
            respond(204)

            await expect(request('/auth/logout', { method: 'POST' })).resolves.toBeNull()
        })

        it('JSON이 아닌 응답은 글자 그대로 돌려준다', async () => {
            respond(200, 'ok')

            await expect(request('/health')).resolves.toBe('ok')
        })

        it('body는 JSON 문자열로 보내고 Content-Type을 붙인다', async () => {
            respondJson(200, {})

            await request('/auth/login', { method: 'POST', body: { email: 'a@b.com' } })

            const [url, options] = fetchMock.mock.calls[0]
            expect(url).toBe('/api/auth/login')
            expect(options.body).toBe('{"email":"a@b.com"}')
            expect(options.headers['Content-Type']).toBe('application/json')
        })

        it('body가 없으면 Content-Type을 붙이지 않는다', async () => {
            respondJson(200, {})

            await request('/auth/me')

            expect(fetchMock.mock.calls[0][1].headers['Content-Type']).toBeUndefined()
        })

        it('FormData는 그대로 보내고 Content-Type을 붙이지 않는다', async () => {
            respondJson(201, {})
            const formData = new FormData()
            formData.append('file', new File(['내용'], 'guide.txt', { type: 'text/plain' }))

            await request('/documents', { method: 'POST', body: formData })

            const options = fetchMock.mock.calls[0][1]
            expect(options.body).toBe(formData)
            expect(options.headers['Content-Type']).toBeUndefined()
        })
    })

    describe('서버 연결 실패', () => {
        it('서버에 연결하지 못하면 연결 실패 메시지와 status 0을 준다', async () => {
            fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))

            const error = await catchError(request('/auth/me'))

            expect(error).toBeInstanceOf(ApiError)
            expect(error.status).toBe(0)
            expect(error.message).toBe(NETWORK_MESSAGE)
        })

        it.each([502, 503])('%i 응답은 서버 연결 실패로 안내한다', async (status) => {
            respond(status, 'Bad Gateway')

            const error = await catchError(request('/auth/me'))

            expect(error.status).toBe(status)
            expect(error.message).toBe(NETWORK_MESSAGE)
        })

        it('사용자가 취소한 요청은 연결 실패로 바꾸지 않고 그대로 넘긴다', async () => {
            fetchMock.mockRejectedValue(new DOMException('aborted', 'AbortError'))

            const error = await catchError(request('/chat'))

            expect(error.name).toBe('AbortError')
            expect(error).not.toBeInstanceOf(ApiError)
        })
    })

    describe('에러 메시지 만들기', () => {
        it('서버가 보낸 글자 메시지를 그대로 쓴다 (로그인 실패)', async () => {
            respond(401, '이메일 또는 비밀번호가 올바르지 않습니다.')

            const error = await catchError(request('/auth/login', { method: 'POST', skipSessionExpiry: true }))

            expect(error.status).toBe(401)
            expect(error.message).toBe('이메일 또는 비밀번호가 올바르지 않습니다.')
        })

        it('JSON의 message를 쓴다', async () => {
            respondJson(400, { message: '파일 형식이 올바르지 않습니다.' })

            const error = await catchError(request('/documents', { method: 'POST' }))

            expect(error.message).toBe('파일 형식이 올바르지 않습니다.')
        })

        it('Spring 기본 에러 JSON은 원문 대신 기본 문장을 보여준다', async () => {
            respondJson(403, { timestamp: '2026-12-04T00:00:00', status: 403, error: 'Forbidden', path: '/api/documents' })

            const error = await catchError(request('/documents', { method: 'POST' }))

            expect(error.message).toBe('이 기능을 사용할 권한이 없습니다.')
            expect(error.message).not.toContain('timestamp')
        })

        it('AI 채팅 에러 형식에서 메시지·코드·요청 ID를 꺼낸다', async () => {
            respondJson(429, { requestId: 'req-123', error: { code: 'RATE_LIMITED', message: '잠시 후 다시 질문해주세요.' } })

            const error = await catchError(request('/chat', { method: 'POST' }))

            expect(error.message).toBe('잠시 후 다시 질문해주세요.')
            expect(error.code).toBe('RATE_LIMITED')
            expect(error.requestId).toBe('req-123')
        })

        it('HTML 에러 페이지는 화면에 보여주지 않고 기본 문장을 쓴다', async () => {
            respond(404, '<!DOCTYPE html><html><body>Not Found</body></html>', 'text/html')

            const error = await catchError(request('/nothing'))

            expect(error.message).toBe('요청한 정보를 찾을 수 없습니다.')
        })

        it.each([
            ['글자 메시지', 'NullPointerException at ...', 'text/plain'],
            ['HTML', '<html>Internal Server Error</html>', 'text/html'],
        ])('500 응답은 서버 내용(%s) 대신 기본 문장을 쓴다', async (_, body, contentType) => {
            respond(500, body, contentType)

            const error = await catchError(request('/documents'))

            expect(error.message).toBe(SERVER_MESSAGE)
        })

        it.each([
            [503, 'MODEL_UNAVAILABLE', '답변 모델에 연결할 수 없습니다.'],
            [502, 'INVALID_MODEL_RESPONSE', '답변을 만들지 못했습니다.'],
            [504, 'TIMEOUT', '답변 시간이 초과되었습니다.'],
        ])('서버 메시지를 쓰는 요청에서 에러 코드가 있는 %i 응답(%s)은 서버 메시지와 요청 ID를 쓴다', async (status, code, message) => {
            respondJson(status, { requestId: 'req-9', error: { code, message } })

            const error = await catchError(request('/chat', { method: 'POST', useServerErrorMessage: true }))

            expect(error.message).toBe(message)
            expect(error.code).toBe(code)
            expect(error.requestId).toBe('req-9')
        })

        it('에러 코드가 있어도 메시지가 비어 있으면 기본 문장을 쓴다', async () => {
            respondJson(503, { requestId: 'req-9', error: { code: 'NOT_READY', message: '' } })

            const error = await catchError(request('/chat', { method: 'POST', useServerErrorMessage: true }))

            expect(error.message).toBe(SERVER_MESSAGE)
            expect(error.code).toBe('NOT_READY')
        })

        it.each([
            [502, NETWORK_MESSAGE],
            [503, NETWORK_MESSAGE],
            [500, SERVER_MESSAGE],
        ])('옵션이 없는 요청(기존 API)은 에러 코드가 있어도 %i 응답에 기본 문장을 쓴다', async (status, expected) => {
            respondJson(status, { error: { code: 'DB_ERROR', message: 'SQL 오류: users 테이블을 찾을 수 없습니다.' } })

            const error = await catchError(request('/documents'))

            expect(error.message).toBe(expected)
            expect(error.message).not.toContain('SQL')
        })

        it('옵션은 fetch로 넘기지 않는다', async () => {
            respondJson(200, {})

            await request('/chat', { method: 'POST', useServerErrorMessage: true })

            expect(fetchMock.mock.calls[0][1]).not.toHaveProperty('useServerErrorMessage')
        })

        it('504 응답은 시간 초과로 안내한다', async () => {
            respond(504)

            const error = await catchError(request('/chat', { method: 'POST' }))

            expect(error.message).toBe('서버 응답 시간이 초과되었습니다. 잠시 후 다시 시도해주세요.')
        })

        it('기본 문장이 없는 상태코드는 상태코드를 포함해 안내한다', async () => {
            respond(418)

            const error = await catchError(request('/teapot'))

            expect(error.message).toBe('요청에 실패했습니다. (418)')
        })
    })

    describe('세션 만료 (401)', () => {
        it('일반 요청에서 401이 오면 세션 만료 처리 함수를 한 번 실행한다', async () => {
            const handler = vi.fn()
            setUnauthorizedHandler(handler)
            respond(401, '로그인이 필요합니다.')

            const error = await catchError(request('/documents'))

            expect(handler).toHaveBeenCalledTimes(1)
            expect(error.status).toBe(401)
        })

        it('세션 만료 후에도 요청을 자동으로 다시 보내지 않는다', async () => {
            setUnauthorizedHandler(vi.fn())
            respond(401)

            await catchError(request('/documents', { method: 'POST' }))

            expect(fetchMock).toHaveBeenCalledTimes(1)
        })

        it('skipSessionExpiry 요청(로그인 등)은 401이어도 세션 만료로 처리하지 않는다', async () => {
            const handler = vi.fn()
            setUnauthorizedHandler(handler)
            respond(401, '이메일 또는 비밀번호가 올바르지 않습니다.')

            await catchError(request('/auth/login', { method: 'POST', skipSessionExpiry: true }))

            expect(handler).not.toHaveBeenCalled()
        })

        it('403은 세션 만료가 아니다', async () => {
            const handler = vi.fn()
            setUnauthorizedHandler(handler)
            respond(403)

            await catchError(request('/documents', { method: 'POST' }))

            expect(handler).not.toHaveBeenCalled()
        })

        it('처리 함수가 등록되지 않았어도 401 에러를 정상적으로 던진다', async () => {
            respond(401)

            const error = await catchError(request('/documents'))

            expect(error.status).toBe(401)
            expect(error.message).toBe('로그인이 필요합니다.')
        })
    })
})
