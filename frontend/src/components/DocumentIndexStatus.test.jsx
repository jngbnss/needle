import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import DocumentIndexStatus from './DocumentIndexStatus.jsx'
import { useAuth } from '../contexts/AuthContext.jsx'
import { getDocument, indexDocument } from '../api/documents.js'

vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))
vi.mock('../api/documents.js', () => ({ getDocument: vi.fn(), indexDocument: vi.fn() }))
const document = { id: 1, name: 'guide.txt', indexStatus: 'FAILED' }
beforeEach(() => {
    vi.resetAllMocks()
    useAuth.mockReturnValue({ user: { role: 'MANAGER' } })
})

describe('문서 검색 준비 상태', () => {
    it('실패해도 원본이 남아 있음을 안내하고 재시도 성공을 반영한다', async () => {
        const completed = { ...document, indexStatus: 'COMPLETED' }
        indexDocument.mockResolvedValue(completed)
        const update = vi.fn()
        const user = userEvent.setup()
        render(<DocumentIndexStatus document={document} onUpdated={update} />)
        expect(screen.getByText(/문서는 저장되어 있습니다/)).toBeInTheDocument()
        await user.click(screen.getByRole('button', { name: 'guide.txt 검색 준비 재시도' }))
        expect(indexDocument).toHaveBeenCalledWith(1)
        expect(update).toHaveBeenCalledWith(completed)
    })

    it('직원은 상태 조회만 가능하고 재시도 버튼은 보지 못한다', async () => {
        useAuth.mockReturnValue({ user: { role: 'EMPLOYEE' } })
        getDocument.mockResolvedValue(document)
        const user = userEvent.setup()
        const update = vi.fn()
        render(<DocumentIndexStatus document={document} onUpdated={update} />)
        expect(screen.queryByRole('button', { name: /재시도/ })).not.toBeInTheDocument()
        await user.click(screen.getByRole('button', { name: 'guide.txt 상태 새로고침' }))
        expect(update).toHaveBeenCalledWith(document)
    })

    it('재시도 중 중복 제출을 막는다', async () => {
        indexDocument.mockReturnValue(new Promise(() => {}))
        const user = userEvent.setup()
        render(<DocumentIndexStatus document={document} onUpdated={vi.fn()} />)
        const button = screen.getByRole('button', { name: 'guide.txt 검색 준비 재시도' })
        await user.click(button)
        await user.click(button)
        expect(button).toBeDisabled()
        expect(indexDocument).toHaveBeenCalledTimes(1)
    })

    it('실패 안내와 최신 상태를 함께 반영하고 POST는 재전송하지 않는다', async () => {
        indexDocument.mockRejectedValue(new Error('문서 처리 실패'))
        getDocument.mockResolvedValue(document)
        const update = vi.fn()
        const user = userEvent.setup()
        render(<DocumentIndexStatus document={document} onUpdated={update} />)
        await user.click(screen.getByRole('button', { name: 'guide.txt 검색 준비 재시도' }))
        expect(await screen.findByRole('alert')).toHaveTextContent('문서 처리 실패')
        expect(indexDocument).toHaveBeenCalledTimes(1)
        expect(update).toHaveBeenCalledWith(document)
    })

    it('완료 문서에는 재시도 버튼을 표시하지 않는다', () => {
        render(<DocumentIndexStatus document={{ ...document, indexStatus: 'COMPLETED' }} onUpdated={vi.fn()} />)
        expect(screen.getByText('검색 준비 완료')).toBeInTheDocument()
        expect(screen.queryByRole('button', { name: /재시도/ })).not.toBeInTheDocument()
    })
})
