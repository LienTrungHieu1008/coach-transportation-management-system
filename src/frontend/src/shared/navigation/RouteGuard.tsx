import type { ReactNode } from 'react'
import { useSession } from '../session/sessionContext'
import { formatRoleLabel, type UserRole } from '../session/sessionTypes'
import { useNavigation } from './navigationContext'
import type { AppRoute } from './navigationTypes'

type RouteGuardProps = {
  children: ReactNode
  allowedRoles?: readonly UserRole[]
  returnToRoute?: AppRoute
  title?: string
}

export function RouteGuard({
  children,
  allowedRoles,
  returnToRoute,
  title = 'Khu vực cần đăng nhập',
}: RouteGuardProps) {
  const session = useSession()
  const navigation = useNavigation()

  if (session.status === 'loading') {
    return (
      <section className="page-section">
        <div className="empty-state loading-state" role="status">
          <h2>Đang kiểm tra phiên đăng nhập</h2>
          <p>Đang xác minh trạng thái phiên hiện tại với máy chủ.</p>
        </div>
      </section>
    )
  }

  if (session.status === 'error') {
    return (
      <section className="page-section">
        <div className="empty-state error-state" role="alert">
          <span>!</span>
          <h2>Không thể xác minh phiên đăng nhập</h2>
          <p>
            {session.restoreError ??
              'Dịch vụ xác thực tạm thời không phản hồi hoặc chưa sẵn sàng. Vui lòng thử lại.'}
          </p>
          <div className="error-actions">
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                void session.refreshSession()
              }}
            >
              Thử lại
            </button>
            <button
              type="button"
              className="outline-button"
              onClick={() => navigation.navigate('home')}
            >
              Về trang tìm chuyến
            </button>
          </div>
        </div>
      </section>
    )
  }

  if (!session.user) {
    return (
      <section className="page-section">
        <div className="empty-state error-state" role="alert">
          <span>401</span>
          <h2>{title}</h2>
          <p>
            Bạn cần đăng nhập để tiếp tục thao tác này. Mọi lựa chọn hiện tại (bao gồm ghế đã chọn)
            sẽ được giữ nguyên sau khi đăng nhập.
          </p>
          <div className="error-actions">
            <button
              type="button"
              className="primary-button"
              onClick={() => navigation.navigate('login', { returnTo: returnToRoute ?? navigation.route })}
            >
              Đăng nhập để tiếp tục
            </button>
            <button
              type="button"
              className="outline-button"
              onClick={() => navigation.navigate('home')}
            >
              Về trang tìm chuyến
            </button>
          </div>
        </div>
      </section>
    )
  }

  if (allowedRoles && allowedRoles.length > 0 && !allowedRoles.includes(session.user.role)) {
    const requiredText = allowedRoles.map(formatRoleLabel).join(', ')
    return (
      <section className="page-section">
        <div className="empty-state error-state" role="alert">
          <span>403</span>
          <h2>Không có quyền truy cập</h2>
          <p>
            Tài khoản hiện tại ({formatRoleLabel(session.user.role)}) không được phép truy cập chức
            năng dành cho: {requiredText}.
          </p>
          <div className="error-actions">
            <button
              type="button"
              className="outline-button"
              onClick={() => navigation.navigate('home')}
            >
              Về trang tìm chuyến
            </button>
          </div>
        </div>
      </section>
    )
  }

  return <>{children}</>
}
