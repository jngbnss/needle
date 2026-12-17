import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import Approvals from './Approvals.jsx'
import { getPendingUsers, approveUser, getDepartments, createDepartment } from '../api/admin.js'

vi.mock('../api/admin.js', () => ({ getPendingUsers: vi.fn(), approveUser: vi.fn(), getDepartments: vi.fn(), createDepartment: vi.fn() }))
beforeEach(() => { vi.resetAllMocks(); getDepartments.mockResolvedValue([{ id: 10, name: '개발팀' }]) })

describe('가입 승인', () => {
    it('빈 목록에서도 새로고침하여 새 가입자를 확인한다', async () => {
        getPendingUsers.mockResolvedValueOnce([]).mockResolvedValueOnce([{ id: 2, name: '신입', email: 'member@example.test' }])
        const user = userEvent.setup()
        render(<Approvals />)
        await screen.findByText('승인 대기 회원이 없습니다.')
        await user.click(screen.getByRole('button', { name: '목록 새로고침' }))
        expect(await screen.findByRole('button', { name: '신입 승인' })).toBeInTheDocument()
        expect(getPendingUsers).toHaveBeenCalledTimes(2)
    })

    it('부서를 추가하고 선택해야 승인할 수 있다', async () => {
        getPendingUsers.mockResolvedValue([{ id: 2, name: '신입', email: 'member@example.test' }])
        getDepartments.mockResolvedValue([])
        createDepartment.mockResolvedValue({ id: 20, name: '신규팀' })
        approveUser.mockResolvedValue(null)
        const user = userEvent.setup()
        render(<Approvals />)
        await user.click(await screen.findByRole('button', { name: '신입 승인' }))
        expect(await screen.findByRole('alert')).toHaveTextContent('부서를 선택해주세요.')
        expect(approveUser).not.toHaveBeenCalled()
        await user.type(screen.getByLabelText('새 부서 이름'), '신규팀')
        await user.click(screen.getByRole('button', { name: '부서 추가' }))
        await screen.findByRole('option', { name: '신규팀' })
        await user.selectOptions(screen.getByLabelText('신입 부서'), '20')
        await user.click(screen.getByRole('button', { name: '신입 승인' }))
        await screen.findByText('가입을 승인했습니다.')
        expect(approveUser).toHaveBeenCalledWith(2, 20)
    })
    it('목록 조회 실패 후 다시 조회할 수 있다', async () => {
        getPendingUsers.mockRejectedValueOnce(new Error('목록 조회 실패')).mockResolvedValue([])
        const user = userEvent.setup()
        render(<Approvals />)
        await screen.findByRole('alert')
        await user.click(screen.getByRole('button', { name: '목록 새로고침' }))
        await screen.findByText('승인 대기 회원이 없습니다.')
    })

    it('승인 실패 시 목록을 유지하고 재시도하며 중복 제출을 막는다', async () => {
        getPendingUsers.mockResolvedValue([{ id: 2, name: '신입', email: 'member@example.test' }])
        approveUser.mockRejectedValueOnce(new Error('승인 실패'))
        const user = userEvent.setup()
        render(<Approvals />)
        await screen.findByRole('button', { name: '신입 승인' })
        await user.selectOptions(screen.getByLabelText('신입 부서'), '10')
        await user.click(screen.getByRole('button', { name: '신입 승인' }))
        await screen.findByRole('alert')
        let finish
        approveUser.mockImplementationOnce(() => new Promise((resolve) => { finish = resolve }))
        await user.click(screen.getByRole('button', { name: '신입 승인' }))
        expect(screen.getByRole('button', { name: '신입 승인' })).toBeDisabled()
        await user.click(screen.getByRole('button', { name: '신입 승인' }))
        expect(approveUser).toHaveBeenCalledTimes(2)
        finish()
        await screen.findByText('가입을 승인했습니다.')
    })
})
