import { useState } from 'react'
import { Button } from '../../ui/controls'
import { ErrorNotice } from '../../ui/layout'
import type { Invite } from './fund'

/** Link mời vừa tạo, kèm nút chia sẻ và sao chép (Figma 10). */
export function InviteShare({ invite, inviterName, onDone }: { invite: Invite; inviterName: string; onDone: () => void }) {
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const canShare = typeof navigator.share === 'function'

  async function copy() {
    setError(null)
    try {
      await navigator.clipboard.writeText(invite.inviteUrl)
      setCopied(true)
    } catch {
      setError('Không sao chép được. Nhấn giữ link phía trên để sao chép.')
    }
  }

  async function share() {
    try {
      await navigator.share({ title: 'Plandi', text: `${inviterName} mời bạn dùng ngân sách chung trên Plandi`, url: invite.inviteUrl })
    } catch (err) {
      // Người dùng tự đóng bảng chia sẻ thì thôi; lỗi khác thì sao chép thay.
      if (!(err instanceof DOMException && err.name === 'AbortError')) await copy()
    }
  }

  return (
    <>
      <div className="intro">
        <h1 className="title">Gửi link cho người yêu</h1>
        <p className="muted">Người yêu mở link, đăng nhập hoặc tạo tài khoản là vào được ngân sách chung của hai bạn.</p>
      </div>
      <section className="card link-box" aria-label="Link mời">
        <p className="link-url">{invite.inviteUrl}</p>
        <p className="caption muted">
          Dùng một lần · hết hạn {new Date(invite.expiresAt).toLocaleDateString('vi-VN')}
        </p>
      </section>
      {canShare && <Button onClick={share}>Chia sẻ link</Button>}
      <Button kind={canShare ? 'secondary' : 'primary'} onClick={copy}>
        {copied ? 'Đã sao chép' : 'Sao chép link'}
      </Button>
      <ErrorNotice message={error} />
      <p className="center caption muted">Chưa ai vào thì bạn vẫn đặt ngân sách chung trước được.</p>
      <div className="spacer" />
      <button type="button" className="text-button text-button-brand center-self" onClick={onDone}>
        Để sau
      </button>
    </>
  )
}
