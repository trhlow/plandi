import { useEffect, useState } from 'react'
import type { Me } from '../../lib/useSession'
import { Card, Intro, Link, Screen } from '../../ui/layout'
import { fetchFunds, forgetCoupleFund, localStore, noticeClosedCoupleFund } from '../fund/fund'

// Trang chủ tạm cho đến Task 29 (gợi ý kế hoạch cuối tuần).
export function HomePage({ me }: { me: Me }) {
  const [coupleClosed, setCoupleClosed] = useState(false)

  useEffect(() => {
    fetchFunds()
      .then((funds) => setCoupleClosed(noticeClosedCoupleFund(localStore(), me.id, funds)))
      .catch(() => {})
  }, [me.id])

  function dismiss() {
    forgetCoupleFund(localStore(), me.id)
    setCoupleClosed(false)
  }

  return (
    <Screen>
      {coupleClosed && (
        <section className="card card-brand banner" role="status" aria-labelledby="closed-title">
          <h2 id="closed-title">Ngân sách chung đã đóng</h2>
          <p className="caption muted">Những khoản bạn đã ghi vẫn được giữ, chỉ mình bạn xem được.</p>
          <button type="button" className="text-button text-button-brand" onClick={dismiss}>Đã hiểu</button>
        </section>
      )}
      <Intro title={`Chào ${me.displayName}`} subtitle="Cuối tuần này đi đâu, ăn gì?" />
      <Card>
        <h2>Gợi ý cuối tuần sắp có</h2>
        <p className="muted">Plandi đang chuẩn bị danh sách quán ở Trà Vinh. Trong lúc chờ, bạn chỉnh hồ sơ và quyền riêng tư nhé.</p>
      </Card>
      <Link to="/ho-so">Mở hồ sơ</Link>
    </Screen>
  )
}
