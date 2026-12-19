import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import Documents from './Documents.jsx'
import { getDocuments } from '../api/documents.js'
import { useAuth } from '../contexts/AuthContext.jsx'

vi.mock('../api/documents.js', () => ({ getDocuments: vi.fn() }))
vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))

const DOCUMENTS = [
    { id: 1, name: 'guide.txt', content: '입사 안내', preview: '입사 안내' },
    { id: 2, name: 'benefits.txt', content: '식대 안내', preview: '식대 안내' },
]

function loginAs(role) {
    useAuth.mockReturnValue({ user: { name: '강다영', role } })
}

function renderDocuments(state) {
    render(
        <MemoryRouter initialEntries={[{ pathname: '/documents', state }]}>
            <Documents />
        </MemoryRouter>
    )
}

describe('문서함 화면', () => {
    beforeEach(() => {
        vi.clearAllMocks()
        loginAs('EMPLOYEE')
    })

    it('불러오는 동안 로딩을 보여주고, 끝나면 문서 목록을 보여준다', async () => {
        getDocuments.mockResolvedValue(DOCUMENTS)
        renderDocuments()

        expect(screen.getByRole('status')).toHaveTextContent('문서를 불러오는 중입니다')
        expect(await screen.findByText('guide.txt')).toBeInTheDocument()
        expect(screen.getByText('benefits.txt')).toBeInTheDocument()
        expect(screen.getByText('식대 안내')).toBeInTheDocument()
        expect(screen.getByText('총 2개')).toBeInTheDocument()
        expect(screen.queryByRole('status')).not.toBeInTheDocument()
    })

    describe('문서가 없을 때', () => {
        it('직원에게는 관리자가 등록하면 보인다고 안내한다', async () => {
            getDocuments.mockResolvedValue([])
            renderDocuments()

            expect(await screen.findByText('등록된 문서가 없습니다.')).toBeInTheDocument()
            expect(screen.getByText('관리자가 문서를 등록하면 여기에 표시됩니다.')).toBeInTheDocument()
        })

        it('매니저에게는 문서 등록을 안내한다', async () => {
            loginAs('MANAGER')
            getDocuments.mockResolvedValue([])
            renderDocuments()

            expect(await screen.findByText('문서 등록에서 TXT 문서를 올려주세요.')).toBeInTheDocument()
        })
    })

    describe('불러오기 실패', () => {
        it('에러 메시지와 다시 시도 버튼을 보여준다', async () => {
            getDocuments.mockRejectedValue(new Error('서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.'))
            renderDocuments()

            const alert = await screen.findByRole('alert')
            expect(alert).toHaveTextContent('서버에 연결할 수 없습니다.')
            expect(screen.getByRole('button', { name: '다시 시도' })).toBeInTheDocument()
        })

        it('다시 시도하면 목록을 다시 불러온다', async () => {
            getDocuments.mockRejectedValueOnce(new Error('서버에 연결할 수 없습니다.'))
            getDocuments.mockResolvedValueOnce(DOCUMENTS)
            const user = userEvent.setup()
            renderDocuments()

            await user.click(await screen.findByRole('button', { name: '다시 시도' }))

            expect(await screen.findByText('guide.txt')).toBeInTheDocument()
            expect(getDocuments).toHaveBeenCalledTimes(2)
            expect(screen.queryByRole('alert')).not.toBeInTheDocument()
        })
    })

    describe('문서 등록 버튼', () => {
        it.each(['MANAGER', 'ADMIN'])('%s에게는 문서 등록 링크를 보여준다', async (role) => {
            loginAs(role)
            getDocuments.mockResolvedValue(DOCUMENTS)
            renderDocuments()

            expect(await screen.findByRole('link', { name: '문서 등록' })).toHaveAttribute('href', '/documents/new')
        })

        it('직원에게는 문서 등록 링크를 보여주지 않는다', async () => {
            getDocuments.mockResolvedValue(DOCUMENTS)
            renderDocuments()

            await screen.findByText('guide.txt')
            expect(screen.queryByRole('link', { name: '문서 등록' })).not.toBeInTheDocument()
        })
    })
     describe('등록 완료 안내', () => {
        it('문서 등록 화면에서 넘어오면 등록한 파일 이름을 안내한다', async () => {
            getDocuments.mockResolvedValue(DOCUMENTS)
            renderDocuments({ uploadedName: 'guide.txt' })

            // 목록 조회가 끝난 뒤 검사해, 테스트 종료 후 상태 변경(act 경고)을 막는다.
            await screen.findByRole('link', { name: 'guide.txt' })
            expect(screen.getByText("'guide.txt' 문서를 등록했습니다.")).toBeInTheDocument()
        })

        it('그냥 들어오면 등록 완료 안내를 보여주지 않는다', async () => {
            getDocuments.mockResolvedValue(DOCUMENTS)
            renderDocuments()

            await screen.findByText('guide.txt')
            expect(screen.queryByText(/문서를 등록했습니다/)).not.toBeInTheDocument()
        })
    })
})
