vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: () => ({ user: { role: 'MANAGER' } }) }))
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom'
import DocumentUpload from './DocumentUpload.jsx'
import { uploadDocument } from '../api/documents.js'

vi.mock('../api/documents.js', () => ({ uploadDocument: vi.fn() }))

// 이동한 뒤 넘겨받은 정보(state)를 확인하기 위한 가짜 문서함
function DocumentsStub() {
    const location = useLocation()
    return <p>문서함 페이지 {location.state?.uploadedName}</p>
}

function renderUpload() {
    render(
        <MemoryRouter initialEntries={['/documents/new']}>
            <Routes>
                <Route path="/documents/new" element={<DocumentUpload />} />
                <Route path="/documents" element={<DocumentsStub />} />
            </Routes>
        </MemoryRouter>
    )
}

function makeFile(name, content = '입사 안내') {
    return new File([content], name, { type: 'text/plain' })
}

// accept 속성과 상관없이 어떤 파일이든 고를 수 있게 (잘못된 파일 테스트용)
const setupUser = () => userEvent.setup({ applyAccept: false })
const fileInput = () => screen.getByLabelText('파일 선택')
const submitButton = () => screen.getByRole('button', { name: '등록' })

describe('문서 등록 화면', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    it('등록할 수 있는 파일 조건을 미리 안내한다', () => {
        renderUpload()

        expect(screen.getByText('UTF-8로 저장된 TXT 파일만 등록할 수 있습니다.')).toBeInTheDocument()
        expect(screen.getByText(/1MB 이하/)).toBeInTheDocument()
    })

    describe('파일 검사', () => {
        it('파일을 고르지 않고 등록하면 안내하고 요청하지 않는다', async () => {
            const user = setupUser()
            renderUpload()

            await user.click(submitButton())

            expect(screen.getByRole('alert')).toHaveTextContent('업로드할 파일을 선택해주세요.')
            expect(uploadDocument).not.toHaveBeenCalled()
        })

        it('TXT가 아닌 파일은 고르자마자 안내하고, 등록해도 요청하지 않는다', async () => {
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.pdf'))
            expect(screen.getByRole('alert')).toHaveTextContent('TXT 파일만 업로드할 수 있습니다.')

            await user.click(submitButton())
            expect(uploadDocument).not.toHaveBeenCalled()
        })

        it('빈 파일은 안내한다', async () => {
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('empty.txt', ''))

            expect(screen.getByRole('alert')).toHaveTextContent('빈 파일은 업로드할 수 없습니다.')
        })

        it('올바른 파일을 고르면 이름과 크기를 보여주고 안내를 지운다', async () => {
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.pdf'))
            await user.upload(fileInput(), makeFile('guide.txt', 'abc'))

            expect(screen.getByText('guide.txt · 3 B')).toBeInTheDocument()
            expect(screen.queryByRole('alert')).not.toBeInTheDocument()
        })
    })

    describe('업로드', () => {
        it('성공하면 고른 파일을 보내고 문서함으로 이동하며 등록한 파일 이름을 넘긴다', async () => {
            const file = makeFile('guide.txt')
            uploadDocument.mockResolvedValue({ id: 1, name: 'guide.txt' })
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), file)
            await user.click(submitButton())

            expect(uploadDocument).toHaveBeenCalledWith(file, { visibility: 'DEPARTMENT', departmentId: '' })
            expect(await screen.findByText('문서함 페이지 guide.txt')).toBeInTheDocument()
        })

        it('업로드 중에는 버튼과 파일 선택을 막고, 여러 번 눌러도 한 번만 요청한다', async () => {
            uploadDocument.mockReturnValue(new Promise(() => {}))
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.txt'))
            await user.click(submitButton())
            await user.click(screen.getByRole('button', { name: '등록 중...' }))

            expect(screen.getByRole('button', { name: '등록 중...' })).toBeDisabled()
            expect(fileInput()).toBeDisabled()
            expect(uploadDocument).toHaveBeenCalledTimes(1)
        })

        it('서버가 거절(400)하면 파일 형식 확인을 함께 안내하고 다시 등록할 수 있다', async () => {
            uploadDocument.mockRejectedValue(Object.assign(new Error('입력한 내용을 다시 확인해주세요.'), { status: 400 }))
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.txt'))
            await user.click(submitButton())

            expect(await screen.findByRole('alert')).toHaveTextContent('UTF-8로 저장된 TXT 파일인지 확인해주세요.')
            expect(submitButton()).toBeEnabled()
        })

        it('연결이 끊기면 저장 여부 확인을 안내하고 자동으로 다시 보내지 않는다', async () => {
            uploadDocument.mockRejectedValue(
                Object.assign(new Error('서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.'), { status: 0 })
            )
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.txt'))
            await user.click(submitButton())

            expect(await screen.findByRole('alert')).toHaveTextContent('문서함에서 저장 여부를 확인한 뒤 다시 시도해주세요.')
            expect(uploadDocument).toHaveBeenCalledTimes(1)
        })

        it('권한이 없으면(403) 서버 안내를 그대로 보여준다', async () => {
            uploadDocument.mockRejectedValue(Object.assign(new Error('이 기능을 사용할 권한이 없습니다.'), { status: 403 }))
            const user = setupUser()
            renderUpload()

            await user.upload(fileInput(), makeFile('guide.txt'))
            await user.click(submitButton())

            expect(await screen.findByRole('alert')).toHaveTextContent('이 기능을 사용할 권한이 없습니다.')
        })
    })

    it('취소를 누르면 문서함으로 돌아간다', () => {
        renderUpload()

        expect(screen.getByRole('link', { name: '취소' })).toHaveAttribute('href', '/documents')
    })
})
