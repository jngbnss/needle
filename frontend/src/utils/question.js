export const MAX_QUESTION_LENGTH = 2000

const EDGE_WHITE_SPACE = /^\p{White_Space}+|\p{White_Space}+$/gu

// 이모지도 1자로 세기 위해 코드 포인트 기준
export function countCodePoints(text) {
    return [...text].length
}

export function normalizeQuestion(text) {
    return text.replace(EDGE_WHITE_SPACE, '')
}

export function validateQuestion(text) {
    const value = normalizeQuestion(text)

    if (!value) {
        return { value, error: '질문을 입력해주세요.' }
    }
    if (value.includes('\u0000') || !value.isWellFormed()) {
        return { value, error: '질문에 사용할 수 없는 문자가 있습니다.' }
    }
    if (countCodePoints(value) > MAX_QUESTION_LENGTH) {
        return { value, error: `질문은 ${MAX_QUESTION_LENGTH}자 이하로 입력해주세요.` }
    }
    return { value, error: '' }
}
