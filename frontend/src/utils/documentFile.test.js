import { describe, it, expect } from 'vitest'
import { validateDocumentFile, formatFileSize, MAX_DOCUMENT_SIZE } from './documentFile.js'

function makeFile(name, size) {
    return new File(['a'.repeat(size)], name, { type: 'text/plain' })
}

describe('validateDocumentFile', () => {
    it('파일을 고르지 않으면 안내한다', () => {
        expect(validateDocumentFile(null)).toBe('업로드할 파일을 선택해주세요.')
    })

    it('정상 TXT 파일은 통과한다', () => {
        expect(validateDocumentFile(makeFile('guide.txt', 10))).toBe('')
    })

    it('확장자 대소문자는 구분하지 않는다', () => {
        expect(validateDocumentFile(makeFile('GUIDE.TXT', 10))).toBe('')
    })

    it.each(['guide.docx', 'guide.pdf', 'guide.txt.exe', 'guide', '.txt'])('TXT가 아니면 안내한다 (%s)', (name) => {
        expect(validateDocumentFile(makeFile(name, 10))).toBe('TXT 파일만 업로드할 수 있습니다.')
    })

    it('빈 파일은 안내한다', () => {
        expect(validateDocumentFile(makeFile('empty.txt', 0))).toBe('빈 파일은 업로드할 수 없습니다.')
    })

    it('정확히 1MB는 허용한다', () => {
        expect(validateDocumentFile(makeFile('max.txt', MAX_DOCUMENT_SIZE))).toBe('')
    })

    it('1MB를 1바이트라도 넘으면 안내한다', () => {
        expect(validateDocumentFile(makeFile('big.txt', MAX_DOCUMENT_SIZE + 1))).toBe('파일은 1MB 이하여야 합니다.')
    })
})

describe('formatFileSize', () => {
    it.each([
        [500, '500 B'],
        [1536, '1.5 KB'],
        [MAX_DOCUMENT_SIZE, '1.0 MB'],
    ])('%i바이트는 %s로 표시한다', (bytes, text) => {
        expect(formatFileSize(bytes)).toBe(text)
    })
})
