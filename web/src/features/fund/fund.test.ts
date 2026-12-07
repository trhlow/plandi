import { describe, expect, it } from 'vitest'
import { ApiError } from '../../lib/api'
import { forgetCoupleFund, inviteProblem, noticeClosedCoupleFund, type Fund } from './fund'

function memoryStorage(): Storage {
  const data = new Map<string, string>()
  return {
    get length() {
      return data.size
    },
    clear: () => data.clear(),
    getItem: (k) => data.get(k) ?? null,
    key: (i) => [...data.keys()][i] ?? null,
    removeItem: (k) => void data.delete(k),
    setItem: (k, v) => void data.set(k, v),
  }
}

const personal: Fund = { id: 1, kind: 'PERSONAL', memberCount: 1, partnerDisplayName: null }
const couple: Fund = { id: 7, kind: 'COUPLE', memberCount: 2, partnerDisplayName: 'Bình' }

describe('noticeClosedCoupleFund', () => {
  it('shows the banner only after a remembered couple fund disappears', () => {
    const storage = memoryStorage()

    expect(noticeClosedCoupleFund(storage, 42, [personal])).toBe(false)
    expect(noticeClosedCoupleFund(storage, 42, [personal, couple])).toBe(false)
    expect(noticeClosedCoupleFund(storage, 42, [personal])).toBe(true)

    forgetCoupleFund(storage, 42)
    expect(noticeClosedCoupleFund(storage, 42, [personal])).toBe(false)
  })

  it('keeps each account separate on a shared phone', () => {
    const storage = memoryStorage()
    noticeClosedCoupleFund(storage, 42, [personal, couple])

    expect(noticeClosedCoupleFund(storage, 43, [personal])).toBe(false)
  })

  it('never shows the banner when storage is blocked', () => {
    expect(noticeClosedCoupleFund(null, 42, [personal])).toBe(false)
  })
})

describe('inviteProblem', () => {
  it('names the reason the link cannot be used', () => {
    expect(inviteProblem(new ApiError(410, { code: 'INVITE_EXPIRED' }))?.title).toBe('Link này đã hết hạn')
    expect(inviteProblem(new ApiError(410, { code: 'INVITE_USED' }))?.title).toBe('Link này đã được dùng')
    expect(inviteProblem(new ApiError(410, { code: 'INVITE_REVOKED' }))?.title).toBe('Link này đã bị thu hồi')
    expect(inviteProblem(new ApiError(409, { code: 'SELF_INVITE' }))?.title).toBe('Đây là link bạn tự tạo')
    expect(inviteProblem(new ApiError(409, { code: 'ALREADY_IN_COUPLE' }))?.title).toBe(
      'Bạn đang dùng một ngân sách chung khác',
    )
    expect(inviteProblem(new ApiError(409, { code: 'FUND_FULL' }))?.title).toBe('Ngân sách chung này đã đủ hai người')
    expect(inviteProblem(new ApiError(409, { code: 'FUND_CLOSED' }))?.title).toBe('Ngân sách chung này đã đóng')
    expect(inviteProblem(new ApiError(404, null))?.title).toBe('Link này không đúng')
  })

  it('leaves network and server errors to a retry message', () => {
    expect(inviteProblem(new TypeError('Failed to fetch'))).toBeNull()
    expect(inviteProblem(new ApiError(500, null))).toBeNull()
  })
})
