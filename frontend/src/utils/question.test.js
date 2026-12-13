import { describe, it, expect } from 'vitest'
import { countCodePoints, normalizeQuestion, validateQuestion, MAX_QUESTION_LENGTH } from './question.js'

describe('countCodePoints', () => {
    it('이모지를 1자로 센다', () => {
        expect(countCodePoints('😀')).toBe(1)
        expect('😀'.length).toBe(2)
    })

    it('한글과 줄바꿈을 1자씩 센다', () => {
        expect(countCodePoints('식대\n얼마')).toBe(5)
    })
})

describe('normalizeQuestion', () => {
    it('앞뒤 공백·탭·줄바꿈을 지운다', () => {
        expect(normalizeQuestion(' \t\n식대는?\n ')).toBe('식대는?')
    })

    it('유니코드 공백(전각 공백, NEL)도 지운다', () => {
        expect(normalizeQuestion('　식대는?\u0085')).toBe('식대는?')
    })

    it('질문 안쪽의 공백과 줄바꿈은 유지한다', () => {
        expect(normalizeQuestion('식대는\n 얼마?')).toBe('식대는\n 얼마?')
    })
})

describe('validateQuestion', () => {
    it.each(['', '   ', '\t\n', '　'])('비어 있거나 공백뿐이면 안내한다 (%j)', (text) => {
        expect(validateQuestion(text).error).toBe('질문을 입력해주세요.')
    })

    it('정상 질문은 앞뒤 공백을 뺀 값을 돌려준다', () => {
        expect(validateQuestion('  식대는 얼마인가요?  ')).toEqual({ value: '식대는 얼마인가요?', error: '' })
    })

    it('정확히 2,000자는 허용한다', () => {
        expect(validateQuestion('가'.repeat(MAX_QUESTION_LENGTH)).error).toBe('')
    })

    it('2,001자는 안내한다', () => {
        expect(validateQuestion('가'.repeat(MAX_QUESTION_LENGTH + 1)).error).toBe('질문은 2000자 이하로 입력해주세요.')
    })

    it('이모지 2,000개는 허용하고 2,001개는 안내한다', () => {
        expect(validateQuestion('😀'.repeat(MAX_QUESTION_LENGTH)).error).toBe('')
        expect(validateQuestion('😀'.repeat(MAX_QUESTION_LENGTH + 1)).error).not.toBe('')
    })

    it('앞뒤 공백은 글자 수에서 빠진다', () => {
        expect(validateQuestion(`  ${'가'.repeat(MAX_QUESTION_LENGTH)}  `).error).toBe('')
    })

    it.each([
        ['NUL 문자', '식대\u0000'],
        ['짝이 없는 surrogate', '식대\uD800'],
    ])('%s가 있으면 안내한다', (_, text) => {
        expect(validateQuestion(text).error).toBe('질문에 사용할 수 없는 문자가 있습니다.')
    })
})
