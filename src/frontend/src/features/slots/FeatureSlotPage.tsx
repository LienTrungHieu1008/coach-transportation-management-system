import { useNavigation } from '../../shared/navigation/navigationContext'
import { APP_ROUTES, type AppRoute } from '../../shared/navigation/navigationTypes'
import { useSession } from '../../shared/session/sessionContext'
import { formatRoleLabel } from '../../shared/session/sessionTypes'

export function FeatureSlotPage({ routeId }: { routeId: AppRoute }) {
  const meta = APP_ROUTES[routeId]
  const session = useSession()
  const navigation = useNavigation()

  return (
    <section className="page-section">
      <button type="button" className="back-link" onClick={() => navigation.navigate('home')}>
        ← Quay lại tìm chuyến
      </button>
      <div className="panel handoff-card">
        <span className="section-kicker">KHUNG BÀN GIAO FEATURE · {meta.hash}</span>
        <h1>{meta.label}</h1>
        <p>{meta.ownerNote}</p>
        <p className="read-only-note">
          Phiên hiện tại: <b>{session.user ? session.user.fullName : 'Chưa đăng nhập'}</b> (
          {formatRoleLabel(session.user?.role ?? null)}). Owner của UC này chỉ cần thay component
          tại nhánh route <code>{meta.id}</code> trong <code>App.tsx</code> và dùng{' '}
          <code>apiRequest</code>, <code>useSession</code>, <code>useNavigation</code>.
        </p>
      </div>
    </section>
  )
}
