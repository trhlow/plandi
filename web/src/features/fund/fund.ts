import { api, ApiError } from '../../lib/api'

export type Fund = { id: number; kind: 'PERSONAL' | 'COUPLE'; memberCount: number; partnerDisplayName: string | null }

export type Invite = { inviteUrl: string; expiresAt: string }

export const fetchFunds = () => api.get<Fund[]>('/funds')

export const coupleOf = (funds: Fund[]) => funds.find((f) => f.kind === 'COUPLE') ?? null

// Server không lưu token gốc nên link vừa tạo chỉ có ở đây, chuyền từ màn Chọn chế độ sang màn Ngân sách chung.
// Tải lại trang thì mất; người dùng bấm "Gửi lại link" để có link mới.
let freshInvite: Invite | null = null
export const getFreshInvite = () => freshInvite
export const setFreshInvite = (invite: Invite | null) => {
  freshInvite = invite
}

export function localStore(): Storage | null {
  try {
    return localStorage
  } catch {
    return null
  }
}

const key = (accountId: number) => `plandi.coupleFund.${accountId}`

/**
 * Nhớ ngân sách chung đang dùng trên máy này. Trả về true khi ngân sách đã nhớ không còn trong danh sách, tức là đã
 * đóng: hiện banner. Không cần API riêng; đổi máy thì không thấy banner.
 */
export function noticeClosedCoupleFund(storage: Storage | null, accountId: number, funds: Fund[]): boolean {
  try {
    const couple = coupleOf(funds)
    if (couple) {
      storage?.setItem(key(accountId), String(couple.id))
      return false
    }
    return storage?.getItem(key(accountId)) != null
  } catch {
    return false
  }
}

/** Gọi khi người dùng đã thấy banner, hoặc khi chính họ rời ngân sách chung. */
export function forgetCoupleFund(storage: Storage | null, accountId: number) {
  try {
    storage?.removeItem(key(accountId))
  } catch {
    // Trình duyệt chặn lưu trữ: không có gì để xóa.
  }
}

export type InviteProblem = { title: string; hint: string }

const PROBLEMS: Record<string, InviteProblem> = {
  NOT_FOUND: { title: 'Link này không đúng', hint: 'Kiểm tra lại link, hoặc nhờ người yêu gửi link mới.' },
  INVITE_EXPIRED: { title: 'Link này đã hết hạn', hint: 'Nhờ người yêu mở mục Ngân sách chung và gửi lại link mới.' },
  INVITE_USED: { title: 'Link này đã được dùng', hint: 'Mỗi link chỉ dùng được một lần. Nhờ người yêu gửi link mới.' },
  INVITE_REVOKED: { title: 'Link này đã bị thu hồi', hint: 'Nhờ người yêu gửi link mới.' },
  SELF_INVITE: { title: 'Đây là link bạn tự tạo', hint: 'Gửi link này cho người yêu để hai bạn cùng dùng.' },
  ALREADY_IN_COUPLE: {
    title: 'Bạn đang dùng một ngân sách chung khác',
    hint: 'Rời ngân sách chung hiện tại trong Hồ sơ rồi mở lại link.',
  },
  FUND_FULL: { title: 'Ngân sách chung này đã đủ hai người', hint: 'Mỗi ngân sách chung chỉ có hai người.' },
  FUND_CLOSED: { title: 'Ngân sách chung này đã đóng', hint: 'Nhờ người yêu tạo ngân sách chung mới.' },
}

/** Lý do link không dùng được (spec/SPEC-fund.md, bảng lỗi). null: lỗi mạng hoặc server, cho thử lại. */
export function inviteProblem(err: unknown): InviteProblem | null {
  if (!(err instanceof ApiError)) return null
  if (err.status === 404) return PROBLEMS.NOT_FOUND
  return PROBLEMS[err.problem?.code ?? ''] ?? null
}
