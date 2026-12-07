import { useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { navigate } from '../../lib/router'
import { Button } from '../../ui/controls'
import { ErrorNotice, Screen } from '../../ui/layout'
import { setFreshInvite, type Invite } from './fund'

type Mode = 'solo' | 'couple'

const MODES: { mode: Mode; title: string; description: string }[] = [
  { mode: 'solo', title: 'Đi một mình', description: 'Chỉ có ngân sách cá nhân. Không ai khác thấy chi tiêu của bạn.' },
  {
    mode: 'couple',
    title: 'Cặp đôi',
    description: 'Thêm ngân sách chung với người yêu qua một link mời. Chi tiêu cá nhân của mỗi người vẫn riêng.',
  },
]

/** Sau màn Đồng ý của người mới đăng ký (Figma 09). */
export function ModePage() {
  const [mode, setMode] = useState<Mode>('solo')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function next() {
    if (mode === 'solo') return navigate('/')
    setBusy(true)
    setError(null)
    try {
      setFreshInvite(await api.post<Invite>('/funds/couple'))
      navigate('/ngan-sach-chung')
    } catch (err) {
      const code = err instanceof ApiError ? (err.problem?.code ?? err.status) : null
      if (code === 'ALREADY_IN_COUPLE') return navigate('/ngan-sach-chung')
      setError(code === 429 ? 'Hôm nay bạn đã tạo 10 link mời. Thử lại ngày mai.' : 'Chưa tạo được. Thử lại sau.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Screen>
      <div className="intro">
        <h1 className="title">Bạn dùng Plandi thế nào?</h1>
        <p className="muted">Chọn một cách để bắt đầu. Bạn đổi được sau trong Hồ sơ.</p>
      </div>
      <div role="radiogroup" aria-label="Cách dùng Plandi" className="stack">
        {MODES.map((m) => (
          <label key={m.mode} className="card card-plain choice">
            <span className="choice-text">
              <span className="toggle-title">{m.title}</span>
              <span className="caption muted">{m.description}</span>
            </span>
            <input type="radio" name="mode" checked={mode === m.mode} onChange={() => setMode(m.mode)} />
          </label>
        ))}
      </div>
      <div className="spacer" />
      <ErrorNotice message={error} />
      <Button onClick={next} busy={busy}>Tiếp tục</Button>
    </Screen>
  )
}
