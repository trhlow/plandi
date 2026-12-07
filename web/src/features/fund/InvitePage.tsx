import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { navigate } from '../../lib/router'
import { Button } from '../../ui/controls'
import { Card, ErrorNotice, Intro, Screen } from '../../ui/layout'
import { inviteProblem, type InviteProblem } from './fund'

type Preview = { inviterDisplayName: string; expiresAt: string }

const NETWORK: InviteProblem = { title: 'Chưa mở được lời mời', hint: 'Kiểm tra mạng rồi mở lại link.' }

/** Người được mời mở link #/moi/<token> (Figma 11, 11b). Chưa đăng nhập thì App đưa đi đăng ký trước. */
export function InvitePage({ token }: { token: string }) {
  const path = `/invites/${encodeURIComponent(token)}`
  const [preview, setPreview] = useState<Preview | null>(null)
  const [problem, setProblem] = useState<InviteProblem | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    api.get<Preview>(path).then(setPreview, (err) => setProblem(inviteProblem(err) ?? NETWORK))
  }, [path])

  async function accept() {
    setBusy(true)
    setError(null)
    try {
      await api.post(`${path}/accept`)
      navigate('/ngan-sach-chung')
    } catch (err) {
      const reason = inviteProblem(err)
      if (reason) setProblem(reason)
      else setError('Chưa vào được. Kiểm tra mạng rồi thử lại.')
    } finally {
      setBusy(false)
    }
  }

  if (problem) {
    return (
      <Screen>
        <div className="intro">
          <h1 className="title">{problem.title}</h1>
          <p className="muted">{problem.hint}</p>
        </div>
        <div className="spacer" />
        <Button onClick={() => navigate('/')}>Về trang chủ</Button>
      </Screen>
    )
  }
  if (!preview) return <p className="loading" role="status">Đang tải…</p>

  return (
    <Screen>
      <Intro title={`${preview.inviterDisplayName} mời bạn dùng ngân sách chung`} />
      <Card>
        <ul className="bullets">
          <li>Hai bạn cùng đặt ngân sách và ghi chi tiêu chung.</li>
          <li>Chi tiêu trong ngân sách cá nhân của bạn vẫn chỉ mình bạn thấy.</li>
          <li>Ai rời thì ngân sách chung đóng; mỗi người giữ phần mình đã ghi.</li>
        </ul>
      </Card>
      <div className="spacer" />
      <ErrorNotice message={error} />
      <Button onClick={accept} busy={busy}>Đồng ý</Button>
      <Button kind="secondary" onClick={() => navigate('/')}>Không, cảm ơn</Button>
    </Screen>
  )
}
