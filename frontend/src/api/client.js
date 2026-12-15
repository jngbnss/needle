// 백엔드 API를 호출하는 공통 함수가 모여 있는 파일입니다.
// 모든 요청이 이 함수를 거치게 하면, 주소/헤더/에러 처리를 한 곳에서 관리할 수 있습니다.

// .env 파일의 VITE_API_BASE_URL 값을 사용하고, 없으면 '/api'를 기본값으로 씁니다.
// (Vite에서는 이름이 VITE_로 시작하는 환경변수만 프론트 코드에서 읽을 수 있습니다.)
const BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'

const NETWORK_ERROR_MESSAGE = '서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.'
const SERVER_ERROR_MESSAGE = '서버에 문제가 발생했습니다. 잠시 후 다시 시도해주세요.'

// 서버가 메시지를 안 줬을 때 상태코드별로 보여줄 기본 문장
const DEFAULT_MESSAGES = {
  400: '입력한 내용을 다시 확인해주세요.',
  401: '로그인이 필요합니다.',
  403: '이 기능을 사용할 권한이 없습니다.',
  404: '요청한 정보를 찾을 수 없습니다.',
  409: '다른 데이터와 충돌했습니다. 최신 내용을 확인해주세요.',
  413: '파일 크기가 너무 큽니다.',
  429: '요청이 많습니다. 잠시 후 다시 시도해주세요.',
  504: '서버 응답 시간이 초과되었습니다. 잠시 후 다시 시도해주세요.',
}

// 502, 503: 개발 서버(Vite)가 백엔드에 연결하지 못했을 때 등 → "서버 연결 실패"로 취급
const UNREACHABLE_STATUSES = [502, 503]

/**
 * API 요청 실패를 나타내는 에러.
 * - status: HTTP 상태코드 (서버에 연결조차 못 했으면 0)
 * - code, requestId: 서버(AI 등)가 알려준 에러 코드·요청 ID (없으면 null)
 */
export class ApiError extends Error {
  constructor(message, { status, code = null, requestId = null } = {}) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.requestId = requestId
  }
}

// 로그인한 상태에서 401(세션 만료)이 오면 실행할 함수. AuthContext가 등록함
let unauthorizedHandler = null

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

// 에러 응답 본문에서 메시지를 꺼냄. 형식이 여러 가지라 하나씩 확인
async function readErrorBody(response) {
  const text = await response.text().catch(() => '')
  if (!text) return {}

  try {
    const data = JSON.parse(text)
    // AI 채팅 API 형식: { requestId, error: { code, message } }
    if (data.error && typeof data.error === 'object') {
      return { message: data.error.message, code: data.error.code, requestId: data.requestId }
    }
    // 일반 JSON: { message: '...' }
    // Spring 기본 에러({ timestamp, status, error: 'Forbidden', path })는 message가 없어서 기본 문장을 쓰게 됨
    return { message: typeof data.message === 'string' ? data.message : '' }
  } catch {
    // JSON이 아니면 일반 글자 (예: "이메일 또는 비밀번호가 올바르지 않습니다.")
    // HTML 에러 페이지는 화면에 보여주면 안 되므로 버림
    return { message: text.trim().startsWith('<') ? '' : text }
  }
}

// 상태코드와 응답 본문으로 화면에 보여줄 에러를 만듦
function toApiError(status, body, useServerErrorMessage) {
  // 서버 메시지를 쓰기로 한 요청(AI 채팅)에서, 에러 코드가 있는 응답만 서버 문장을 그대로 씀
  const isStructured = useServerErrorMessage && Boolean(body.code)

  if (UNREACHABLE_STATUSES.includes(status) && !isStructured) {
    return new ApiError(NETWORK_ERROR_MESSAGE, { status })
  }

  const fallback =
    DEFAULT_MESSAGES[status] ?? (status >= 500 ? SERVER_ERROR_MESSAGE : `요청에 실패했습니다. (${status})`)

  // 5xx는 서버 내부 사정이라 사용자에게 의미 없는 문장일 수 있어 기본 문장을 씀
  const useServerMessage = body.message && (status < 500 || isStructured)
  const message = useServerMessage ? body.message : fallback

  return new ApiError(message, { status, code: body.code, requestId: body.requestId })
}

/**
 * 백엔드에 요청을 보내고 JSON 응답을 돌려줍니다.
 *
 * 사용 예:
 *   const users = await request('/users')
 *   const created = await request('/users', { method: 'POST', body: { name: 'kim' } })
 *
 * @param {string} path - '/users' 처럼 BASE_URL 뒤에 붙는 경로
 * @param {object} options - method, body, headers 등 fetch 옵션
 *   skipSessionExpiry: true면 401이 와도 "세션 만료"로 처리하지 않음 (로그인·내 정보 확인용)
 *   useServerErrorMessage: true면 에러 코드가 있는 5xx 응답도 서버 메시지를 그대로 표시 (AI 채팅용)
 * @throws {ApiError} 요청이 실패하면
 */
export async function request(
  path,
  { method = 'GET', body, headers = {}, skipSessionExpiry = false, useServerErrorMessage = false, ...rest } = {}
) {
  method = method.toUpperCase()
  const requestHeaders = { ...headers }
  // 매번 현재 세션의 토큰을 조회해 로그인·다른 탭에서 바뀐 토큰을 재사용하지 않는다.
  // POST는 자동 재시도하지 않는다. 파일 업로드도 같은 검사를 거친다.
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const csrf = await request('/auth/csrf', {
      skipSessionExpiry: true,
      signal: rest.signal,
    })
    if (!csrf || typeof csrf.headerName !== 'string' || !csrf.headerName
      || typeof csrf.token !== 'string' || !csrf.token) {
      throw new ApiError('요청 확인 정보를 받지 못했습니다. 다시 시도해주세요.', { status: 502 })
    }
    requestHeaders[csrf.headerName] = csrf.token
  }

  // 파일 업로드(FormData)는 브라우저가 형식을 정하므로 그대로 보냄
  const isFormData = body instanceof FormData
  const isJson = body !== undefined && !isFormData

  let response
  try {
    response = await fetch(`${BASE_URL}${path}`, {
      method,
      headers: {
        // body가 있을 때만 JSON 형식이라고 알려줍니다.
        ...(isJson && { 'Content-Type': 'application/json' }),
        ...requestHeaders,
      },
      // JS 객체는 그대로 보낼 수 없어서 JSON 문자열로 바꿔서 보냅니다.
      body: isJson ? JSON.stringify(body) : body,
      credentials: 'include',
      ...rest,
    })
  } catch (err) {
    // 사용자가 직접 취소한 요청(AbortController)은 연결 실패가 아니므로 그대로 넘김
    if (err.name === 'AbortError') throw err
    // 그 외: 서버가 꺼져 있거나 인터넷이 끊김
    throw new ApiError(NETWORK_ERROR_MESSAGE, { status: 0 })
  }

  // fetch는 404, 500 같은 에러 응답이어도 예외를 던지지 않습니다.
  // 그래서 response.ok(상태코드 200~299 여부)를 직접 확인해서 에러를 던집니다.
  if (!response.ok) {
    const error = toApiError(response.status, await readErrorBody(response), useServerErrorMessage)

    // 로그인한 상태에서 401 → 세션 만료. 요청을 자동으로 다시 보내지는 않음
    if (response.status === 401 && !skipSessionExpiry) {
      unauthorizedHandler?.()
    }
    throw error
  }

  // 204 No Content처럼 응답 본문이 없는 경우를 처리합니다.
  if (response.status === 204) {
    return null
  }

  const contentType = response.headers.get('Content-Type') || ''
  return contentType.includes('application/json') ? response.json() : response.text()
}
