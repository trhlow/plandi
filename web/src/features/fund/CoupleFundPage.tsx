import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { navigate } from '../../lib/router'
import type { Me } from '../../lib/useSession'
import { Button } from '../../ui/controls'
import { Card, ErrorNotice, Screen } from '../../ui/layout'
import {
  coupleOf,
  fetchFunds,
  forgetCoupleFund,
  getFreshInvite,
  localStore,
  noticeClosedCoupleFund,
  setFreshInvite,
  type Fund,
  type Invite,
} from './fund'
import { InviteShare } from './InviteShare'

function LeaveSheet({ fundId, me, open, onClose }: { fundId: number; me: Me; open: boolean; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (open) dialog.current?.showModal()
    else dialog.current?.close()
  }, [open])

  async function confirm(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await api.post(`/funds/${fundId}/leave`)
      // Chính mình rời thì không cần banner "đã đóng".
      forgetCoupleFund(localStore(), me.id)
      setFreshInvite(null)
      navigate('/')
    } catch (err) {
      // 404: người yêu vừa rời trước, ngân sách đã đóng; về trang chủ để thấy banner.
      if (err instanceof ApiError && err.status === 404) return navigate('/')
      setError('Chưa rời được. Thử lại sau.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <dialog ref={dialog} className="sheet" aria-labelledby="leave-title" onClose={onClose}>
      <form onSubmit={confirm}>
        <div className="grabber" />
        <h2 id="leave-title" className="title">Rời ngân sách chung?</h2>
        <p className="muted">
          Ngân sách chung đóng với cả hai người và không mở lại được. Mỗi người chỉ còn xem những khoản mình đã ghi.
          Tiền thật của hai bạn không bị ảnh hưởng.
        </p>
        <ErrorNotice message={error} />
        <Button type="submit" kind="danger" busy={busy}>Rời ngân sách chung</Button>
        <Button type="button" kind="secondary" onClick={onClose}>Hủy</Button>
      </form>
    </dialog>
  )
}

/** Ngân sách chung của người đang đăng nhập (Figma 10, 12a, 12b, 13). Chưa có thì đưa sang Chọn chế độ. */
export function CoupleFundPage({ me }: { me: Me }) {
  const [fund, setFund] = useState<Fund | null | undefined>(undefined)
  const [invite, setInvite] = useState<Invite | null>(getFreshInvite)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [leaving, setLeaving] = useState(false)

  const load = useCallback(() => {
    fetchFunds()
      .then((funds) => {
        noticeClosedCoupleFund(localStore(), me.id, funds)
        setFund(coupleOf(funds))
      })
      .catch(() => setError('Không tải được ngân sách chung. Thử lại sau.'))
  }, [me.id])

  useEffect(load, [load])

  useEffect(() => {
    if (fund === null) navigate('/chon-che-do')
  }, [fund])

  async function renew(fundId: number) {
    setBusy(true)
    setError(null)
    try {
      setInvite(await api.post<Invite>(`/funds/${fundId}/invites`))
    } catch (err) {
      if (err instanceof ApiError && err.problem?.code === 'FUND_FULL') return load()
      setError(
        err instanceof ApiError && err.status === 429
          ? 'Hôm nay bạn đã tạo 10 link mời. Thử lại ngày mai.'
          : 'Chưa tạo được link. Thử lại sau.',
      )
    } finally {
      setBusy(false)
    }
  }

  function closeInvite() {
    setFreshInvite(null)
    setInvite(null)
  }

  return (
    <Screen title="Ngân sách chung" back="/ho-so">
      {invite ? (
        <InviteShare invite={invite} inviterName={me.displayName} onDone={closeInvite} />
      ) : !fund ? (
        error ? <ErrorNotice message={error} /> : <p className="loading" role="status">Đang tải…</p>
      ) : (
        <>
          <Card>
            <div className="who">
              {fund.partnerDisplayName ? (
                <span className="avatar" aria-hidden="true">{fund.partnerDisplayName.charAt(0).toUpperCase()}</span>
              ) : (
                <span className="avatar avatar-pending" aria-hidden="true">?</span>
              )}
              <div>
                <h2>{fund.partnerDisplayName ?? 'Đang chờ người yêu vào'}</h2>
                <p className="caption muted">
                  {fund.partnerDisplayName ? 'Hai bạn đang dùng chung.' : 'Gửi link để hai bạn cùng dùng.'}
                </p>
              </div>
            </div>
            {!fund.partnerDisplayName && (
              <>
                <Button kind="secondary" busy={busy} onClick={() => renew(fund.id)}>Gửi lại link</Button>
                <p className="caption muted">Gửi lại thì link cũ hết hiệu lực.</p>
              </>
            )}
          </Card>
          <ErrorNotice message={error} />
          {fund.partnerDisplayName && (
            <p className="card card-placeholder center caption muted">Ngân sách tháng và chi tiêu chung sắp có ở đây.</p>
          )}
          <div className="spacer" />
          <Card tone="danger">
            <h2 className="danger-heading">Rời ngân sách chung</h2>
            <p className="caption">Đóng ngân sách chung với cả hai người. Không mở lại được.</p>
            <Button kind="danger" onClick={() => setLeaving(true)}>Rời ngân sách chung</Button>
          </Card>
          <LeaveSheet fundId={fund.id} me={me} open={leaving} onClose={() => setLeaving(false)} />
        </>
      )}
    </Screen>
  )
}
