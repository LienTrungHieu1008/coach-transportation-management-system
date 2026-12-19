export function AuthBrandPane() {
  return (
    <aside className="auth-brand-pane" aria-label="Giới thiệu BusTrip">
      <div className="auth-brand-copy">
        <h2 className="auth-brand-title">BusTrip</h2>
        <p className="auth-brand-slogan">Sẵn sàng vi vu cùng chúng tôi!</p>
      </div>
      <div className="auth-brand-media">
        <img
          className="auth-brand-image"
          src="/images/bus-auth.jpg"
          alt="Xe khách BusTrip di chuyển trên cung đường núi xanh"
          width="720"
          height="960"
        />
      </div>
    </aside>
  )
}
