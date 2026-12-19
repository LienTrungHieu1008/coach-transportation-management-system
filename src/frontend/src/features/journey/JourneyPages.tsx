import { useCallback, useState, type FormEvent } from 'react'
import type { SearchCriteria, SeatAvailability, StopOption, TripDetails, TripSearchItem, TripSearchPage } from '../../shared/api/journeyTypes'
import { MAX_BOOKING_SEATS, type SelectedSeatDraft } from '../../shared/booking/bookingHandoffTypes'
import { JourneyIcon } from './JourneyIcon'
import { describeError } from './journeyErrors'
import { useSeatAvailability, type SeatSelection } from './useSeatAvailability'
import { vietnamDate, type JourneyPage, type LoadState } from './useJourneyState'

const zone = 'Asia/Ho_Chi_Minh'
const money = (n: number | null) => n === null ? 'Chưa có giá' : `${new Intl.NumberFormat('vi-VN').format(n)}đ`
const time = (s: string | null) => s === null ? 'Chưa có giờ' : new Intl.DateTimeFormat('vi-VN', { timeZone: zone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(s))
const fullTime = (s: string) => new Intl.DateTimeFormat('vi-VN', { timeZone: zone, dateStyle: 'short', timeStyle: 'medium' }).format(new Date(s))
const reasonLabels: Record<string, string> = {
  TRIP_NOT_SCHEDULED: 'Chuyến không còn mở bán.',
  BOOKING_CLOSED: 'Đã qua giờ đóng bán chung của chuyến.',
  ESSENTIAL_DATA_INCOMPLETE: 'Thông tin thiết yếu chưa đủ hoặc không còn hoạt động; không thể tiếp tục.',
}

type Navigation = { onNavigate: (page: JourneyPage) => void }

/* Skilens Signature Viewfinder Section Label (TL & BR L-Brackets) */
function ViewfinderTitle({ label, variant = 'dark' }: { label: string; variant?: 'dark' | 'light' }) {
  return (
    <span className={`sk-viewfinder-title sk-viewfinder-${variant}`}>
      <span className="vf-corner vf-tl" aria-hidden="true" />
      <span className="vf-label">{label}</span>
      <span className="vf-corner vf-br" aria-hidden="true" />
    </span>
  )
}

const featuredRoutes = [
  {
    code: '01 · Hà Giang',
    title: 'Đèo Mã Pí Lèng',
    image: '/images/skilens-route-mapileng.jpg',
    alt: 'Xe khách vượt đèo Mã Pí Lèng hùng vĩ nhìn xuống hẻm vực sông Nho Quế xanh ngọc',
  },
  {
    code: '02 · Lào Cai – Lai Châu',
    title: 'Đèo Ô Quy Hồ',
    image: '/images/skilens-route-oquyho.jpg',
    alt: 'Xe khách di chuyển qua đèo Ô Quy Hồ uốn lượn giữa biển mây núi non Tây Bắc',
  },
  {
    code: '03 · Huế – Đà Nẵng',
    title: 'Đèo Hải Vân',
    image: '/images/skilens-coastal-route.jpg',
    alt: 'Xe khách hiện đại di chuyển trên cung đường đèo ven biển nhìn ra đại dương xanh',
  },
  {
    code: '04 · Đà Lạt',
    title: 'Đèo Prenn',
    image: '/images/skilens-mountain-pass.jpg',
    alt: 'Xe khách chạy qua cung đường đèo cao nguyên giữa rừng thông buổi sáng',
  },
  {
    code: '05 · Ninh Thuận',
    title: 'Vịnh Vĩnh Hy',
    image: '/images/skilens-route-vinhhy.jpg',
    alt: 'Xe khách chạy dọc cung đường ven biển vịnh Vĩnh Hy với vách đá và làn nước xanh ngọc',
  },
]

const servicePackages = [
  {
    name: 'Điểm Đón & Trả Chuẩn Xác',
    tag: 'Bước 01',
    image: '/images/skilens-station.jpg',
    alt: 'Bến xe khách hiện đại và khu vực đón trả khách',
    points: [
      'Danh mục điểm phục vụ hiện hành đồng bộ trực tiếp',
      'Xác thực hợp lệ thứ tự điểm đón và điểm trả',
      'Đổi chiều tuyến đường nhanh chỉ với một chạm',
    ],
  },
  {
    name: 'Lộ Trình Dừng & Giá Chặng',
    tag: 'Bước 02',
    image: '/images/skilens-coastal-route.jpg',
    alt: 'Cung đường ven biển với xe khách di chuyển',
    points: [
      'Hiển thị rõ toàn bộ các điểm dừng theo thứ tự',
      'Mốc giờ đến, giờ rời và đóng bán chuẩn Việt Nam (UTC+7)',
      'Giá niêm yết của từng chặng do hệ thống xác minh',
    ],
  },
  {
    name: 'Sơ Đồ Ghế Thời Gian Thực',
    tag: 'Bước 03',
    image: '/images/skilens-bus-interior.jpg',
    alt: 'Khoang ghế xe khách hiện đại nhìn qua cửa sổ toàn cảnh',
    points: [
      'Phân tách rõ từng tầng, vị trí đầu xe và cuối xe',
      'Trạng thái còn trống, không khả dụng và chưa xác minh dễ đọc',
      'Xem sơ đồ ghế chưa tạo giữ chỗ; ghế chỉ được giữ khi xác nhận bước giữ ghế',
    ],
  },
]

const passengerTestimonials = [
  {
    quote: 'Giao diện tra cứu cực kỳ trực quan. Mình dễ dàng xem chính xác giờ đón tại trạm, giá theo từng chặng và sơ đồ ghế tầng dưới trước khi ra bến.',
    author: 'Minh Khôi',
    route: 'Tuyến Cao Nguyên · Hành khách thường xuyên',
    image: '/images/skilens-mountain-pass.jpg',
  },
  {
    quote: 'Điểm mình thích nhất là mọi mốc giờ khởi hành và đóng bán đều hiển thị rõ theo giờ Việt Nam, không còn lo nhầm lẫn giữa các điểm dừng dọc tuyến.',
    author: 'Lan Anh',
    route: 'Tuyến Duyên Hải · Du lịch cuối tuần',
    image: '/images/skilens-coastal-route.jpg',
  },
  {
    quote: 'Chỉ mất vài giây để chọn điểm đón, điểm trả và xem ngay danh sách chuyến phù hợp. Sơ đồ ghế hiển thị rất rõ đâu là ghế trống và ghế đã hết.',
    author: 'Hoàng Nam',
    route: 'Tuyến Liên Tỉnh · Công tác định kỳ',
    image: '/images/skilens-station.jpg',
  },
  {
    quote: 'Trải nghiệm mượt trên cả điện thoại lẫn máy tính. Khi thay đổi điểm đón hoặc đổi chiều hành trình, danh sách chuyến cập nhật minh bạch và chính xác.',
    author: 'Thảo Vy',
    route: 'Tuyến Đêm · Khám phá cảnh đẹp',
    image: '/images/skilens-sunset-cta.jpg',
  },
]

const faqItems = [
  {
    question: 'Làm thế nào để bắt đầu tìm chuyến xe trên BusTrip?',
    answer: 'Bạn chỉ cần chọn Điểm đón, Điểm trả và Ngày lên xe ở thanh tìm kiếm chuyến đi trên cùng, sau đó bấm Tìm chuyến để xem ngay danh sách các chuyến xe khả dụng.',
  },
  {
    question: 'Các mốc giờ khởi hành và đóng bán hiển thị theo múi giờ nào?',
    answer: 'Mọi mốc giờ lên xe, giờ xuống xe, lịch dừng tại từng trạm và thời điểm đóng bán đều được đồng bộ và hiển thị theo giờ Việt Nam (UTC+7).',
  },
  {
    question: 'Giá hiển thị trong kết quả tìm kiếm được tính như thế nào?',
    answer: 'Giá hiển thị là giá niêm yết của đúng đoạn đường giữa điểm đón và điểm trả bạn đã chọn, được hệ thống xác minh trực tiếp tại thời điểm tra cứu.',
  },
  {
    question: 'Xem tình trạng ghế có tự động giữ chỗ hay tạo đặt vé không?',
    answer: 'Không. Xem sơ đồ ghế chưa tạo giữ chỗ hay đặt vé. Ghế chỉ được giữ sau khi bạn chọn ghế, đăng nhập tài khoản hành khách và xác nhận ở bước giữ ghế.',
  },
  {
    question: 'Vì sao sơ đồ ghế đôi khi hiển thị trạng thái "Chưa xác minh"?',
    answer: 'Khi dữ liệu tạm thời cũ hoặc đang kết nối lại với dịch vụ, hệ thống tự động đánh dấu Chưa xác minh thay vì hiển thị ghế trống từ dữ liệu cũ. Bạn có thể bấm Làm mới tình trạng ghế để kiểm tra lại.',
  },
]

function JourneyProgress({ current, onNavigate }: Navigation & { current: number }) {
  const steps = [
    { label: 'Tìm chuyến', page: 'results' as const },
    { label: 'Chi tiết chuyến', page: 'details' as const },
    { label: 'Tình trạng ghế', page: 'seats' as const },
  ]
  return (
    <nav className="journey-progress" aria-label="Tiến trình tra cứu">
      <ol>
        {steps.map((step, i) => (
          <li
            key={step.page}
            className={i === current ? 'step-current' : i < current ? 'step-done' : 'step-upcoming'}
            aria-current={i === current ? 'step' : undefined}
          >
            {i < current ? (
              <button type="button" className="progress-step-link" onClick={() => onNavigate(step.page)}>
                <span className="step-number tabular-value" aria-hidden="true">
                  <JourneyIcon name="check" />
                </span>
                <span className="step-text">
                  <small>Bước 0{i + 1}</small>
                  <b>{step.label}</b>
                </span>
              </button>
            ) : (
              <span className="progress-step-content">
                <span className="step-number tabular-value" aria-hidden="true">0{i + 1}</span>
                <span className="step-text">
                  <small>Bước 0{i + 1}</small>
                  <b>{step.label}</b>
                </span>
              </span>
            )}
          </li>
        ))}
      </ol>
    </nav>
  )
}

function ErrorPanel({ error, onRetry, onNavigate, onDetails }: {
  error: Error
  onRetry: () => void
  onNavigate?: (page: JourneyPage) => void
  onDetails?: () => void
}) {
  const view = describeError(error)
  // Without navigation (e.g. Stop catalogue on Home) retrying is the only recovery available.
  const action = onNavigate ? view.action : 'retry'
  return (
    <div className="empty-state error-state" role="alert">
      <span className="state-icon" aria-hidden="true"><JourneyIcon name="alert" /></span>
      <h2>{view.title}</h2>
      <p>{view.message}</p>
      <div className="error-actions">
        {action === 'retry' && (
          <button type="button" className="outline-button" onClick={onRetry}>
            <JourneyIcon name="refresh" />
            Thử lại
          </button>
        )}
        {action === 'edit-criteria' && (
          <button type="button" className="outline-button" onClick={() => onNavigate?.('home')}>
            Sửa tiêu chí tìm kiếm
          </button>
        )}
        {action === 'back-to-search' && (
          <button type="button" className="outline-button" onClick={() => onNavigate?.('home')}>
            Về trang tìm chuyến
          </button>
        )}
        {action === 'choose-other' && (
          <>
            {onDetails && (
              <button type="button" className="outline-button" onClick={onDetails}>
                Về chi tiết chuyến
              </button>
            )}
            <button type="button" className="outline-button" onClick={() => onNavigate?.('results')}>
              Chọn chuyến khác
            </button>
          </>
        )}
      </div>
    </div>
  )
}

function Loading({ text }: { text: string }) {
  return (
    <div className="empty-state loading-state" role="status">
      <span className="loading-indicator" aria-hidden="true"><span /><span /><span /></span>
      <h2>{text}</h2>
      <p>Đang chờ dữ liệu từ dịch vụ.</p>
    </div>
  )
}

function stopSearchKey(value: string) {
  return value.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/[^a-z0-9]/g, '')
}

function matchingStops(stops: StopOption[], query: string, selectedId: string) {
  const key = stopSearchKey(query)
  return stops.filter(stop => stop.id === selectedId || stopSearchKey(stop.name).includes(key))
}

export function HomePage({ criteria, setCriteria, catalogue, onSubmit, onRetry, onOpenGuide }: {
  criteria: SearchCriteria
  setCriteria: (criteria: SearchCriteria) => void
  catalogue: LoadState<StopOption[]>
  onSubmit: () => void
  onRetry: () => void
  onOpenGuide?: () => void
}) {
  const [message, setMessage] = useState('')
  const [fromQuery, setFromQuery] = useState('')
  const [toQuery, setToQuery] = useState('')
  const [openFaqIndex, setOpenFaqIndex] = useState<number>(0)
  const minDate = vietnamDate()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!catalogue.data?.some(s => s.id === criteria.fromStopId) || !catalogue.data.some(s => s.id === criteria.toStopId)) {
      setMessage('Hãy chọn điểm đón và điểm trả trong danh mục.')
      return
    }
    if (criteria.fromStopId === criteria.toStopId) {
      setMessage('Điểm đón và điểm trả phải khác nhau.')
      return
    }
    if (!/^\d{4}-\d\d-\d\d$/.test(criteria.boardingDate) || criteria.boardingDate < minDate) {
      setMessage('Ngày lên xe không thể nằm trong quá khứ theo giờ Việt Nam.')
      return
    }
    setMessage('')
    onSubmit()
  }

  function resetCriteria() {
    setFromQuery('')
    setToQuery('')
    setCriteria({ fromStopId: '', toStopId: '', boardingDate: minDate })
    setMessage('')
  }

  function swapStops() {
    setFromQuery(toQuery)
    setToQuery(fromQuery)
    setCriteria({
      ...criteria,
      fromStopId: criteria.toStopId,
      toStopId: criteria.fromStopId,
    })
    setMessage('')
  }

  function focusSearchForm() {
    const section = document.getElementById('search-trip')
    section?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    const input = document.getElementById('from-stop')
    input?.focus()
  }

  function selectStopAsOrigin(stopId: string) {
    setFromQuery('')
    setCriteria({
      ...criteria,
      fromStopId: stopId,
      toStopId: criteria.toStopId === stopId ? '' : criteria.toStopId,
    })
    setMessage('')
    focusSearchForm()
  }

  const stops = catalogue.data ?? []
  const isDefaultCriteria = !criteria.fromStopId && !criteria.toStopId && criteria.boardingDate === minDate
  const canSwap = Boolean(criteria.fromStopId || criteria.toStopId) && !catalogue.loading

  return (
    <>
      {/* 1. SKILENS HERO + TOP TRIP SEARCH BAR */}
      <section id="home-top" className="sk-hero">
        <div className="sk-hero-backdrop" aria-hidden="true" />
        <div className="sk-hero-scrim" aria-hidden="true" />

        <div className="sk-hero-container wrap">
          {/* Top Horizontal Trip Search Bar (Điểm đón / Điểm trả / Ngày lên xe) */}
          <div id="search-trip" className="sk-top-search-wrap" aria-label="Thanh tìm kiếm chuyến đi">
            <form className="search-card" onSubmit={submit}>
              <div className="search-fields">
                <div className="field">
                  <label htmlFor="from-stop">
                    <JourneyIcon name="bus" className="field-label-icon" />
                    Điểm đón
                  </label>
                  <span id="from-stop-hint" className="stop-filter-hint">Gõ để lọc, rồi chọn bến</span>
                  <input type="search" className="stop-filter-input" aria-label="Lọc điểm đón" aria-describedby="from-stop-hint" placeholder="Nhập tên bến..." value={fromQuery} onChange={e => { setFromQuery(e.target.value); setCriteria({ ...criteria, fromStopId: '' }) }} />
                  <div className="select-wrap">
                    <select
                      id="from-stop"
                      value={criteria.fromStopId}
                      onChange={e => setCriteria({ ...criteria, fromStopId: e.target.value })}
                      disabled={catalogue.loading}
                    >
                      <option value="">Chọn điểm đón</option>
                      {matchingStops(stops, fromQuery, criteria.fromStopId).map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
                    </select>
                  </div>
                </div>

                <div className="field-swap-wrap">
                  <button
                    type="button"
                    className="swap-button"
                    aria-label="Đổi điểm đón và điểm trả"
                    title="Đổi điểm đón và điểm trả"
                    disabled={!canSwap}
                    onClick={swapStops}
                  >
                    <JourneyIcon name="swap" />
                  </button>
                </div>

                <div className="field">
                  <label htmlFor="to-stop">
                    <JourneyIcon name="pin" className="field-label-icon" />
                    Điểm trả
                  </label>
                  <span id="to-stop-hint" className="stop-filter-hint">Gõ để lọc, rồi chọn bến</span>
                  <input type="search" className="stop-filter-input" aria-label="Lọc điểm trả" aria-describedby="to-stop-hint" placeholder="Nhập tên bến..." value={toQuery} onChange={e => { setToQuery(e.target.value); setCriteria({ ...criteria, toStopId: '' }) }} />
                  <div className="select-wrap">
                    <select
                      id="to-stop"
                      value={criteria.toStopId}
                      onChange={e => setCriteria({ ...criteria, toStopId: e.target.value })}
                      disabled={catalogue.loading}
                    >
                      <option value="">Chọn điểm trả</option>
                      {matchingStops(stops, toQuery, criteria.toStopId).map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
                    </select>
                  </div>
                </div>

                <div className="field date-field">
                  <label htmlFor="boarding-date">
                    <JourneyIcon name="calendar" className="field-label-icon" />
                    Ngày lên xe
                  </label>
                  <input
                    id="boarding-date"
                    type="date"
                    min={minDate}
                    value={criteria.boardingDate}
                    onChange={e => setCriteria({ ...criteria, boardingDate: e.target.value })}
                  />
                </div>
              </div>

              <div className="search-actions-row">
                <p className="prototype-note">
                  <JourneyIcon name="info" />
                  <span>Ngày lên xe theo giờ Việt Nam. Giá và tình trạng chuyến được xác minh khi tra cứu.</span>
                </p>
                <div className="search-button-group">
                  <button
                    type="button"
                    className="outline-button reset-button"
                    disabled={catalogue.loading || (isDefaultCriteria && !message)}
                    onClick={resetCriteria}
                  >
                    <JourneyIcon name="reset" />
                    Đặt lại
                  </button>
                  <button
                    type="submit"
                    className="sk-action sk-action-light search-submit-btn"
                    disabled={catalogue.loading || !stops.length}
                  >
                    <span>Tìm chuyến</span>
                    <span className="sk-action-icon" aria-hidden="true">
                      <JourneyIcon name="search" />
                    </span>
                  </button>
                </div>
              </div>

              {message && <p className="form-notice" role="alert">{message}</p>}
            </form>

            {catalogue.loading && <p className="hero-status" role="status">Đang tải điểm đón, điểm trả…</p>}
            {catalogue.error && <div className="hero-error"><ErrorPanel error={catalogue.error} onRetry={onRetry} /></div>}
            {!catalogue.loading && catalogue.data?.length === 0 && <p className="hero-status" role="status">Chưa có điểm phục vụ.</p>}
          </div>

          {/* Skilens Signature 2-Column Hero Row */}
          <div className="sk-hero-row">
            <div className="sk-hero-title-col">
              <h1>
                Mỗi chuyến đi,<br />
                một <em>hành trình</em> đáng nhớ
              </h1>
              <div className="sk-hero-actions">
                <button type="button" className="sk-action sk-action-dark" onClick={focusSearchForm}>
                  <span>Tìm chuyến ngay</span>
                  <span className="sk-action-icon" aria-hidden="true">
                    <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                  </span>
                </button>
                {onOpenGuide && (
                  <button type="button" className="sk-action sk-action-light" onClick={onOpenGuide}>
                    <span>Hướng dẫn tra cứu</span>
                    <span className="sk-action-icon" aria-hidden="true">
                      <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                    </span>
                  </button>
                )}
              </div>
            </div>

            <button
              type="button"
              className="sk-video-preview"
              onClick={onOpenGuide ?? focusSearchForm}
              aria-label="Mở hướng dẫn tra cứu hành trình"
            >
              <img
                src="/images/skilens-coastal-route.jpg"
                alt="Xe buýt du lịch lăn bánh trên cung đường đèo ven biển"
                className="sk-video-img"
              />
              <span className="sk-video-overlay" aria-hidden="true" />
              <span className="sk-play-btn" aria-hidden="true">
                <JourneyIcon name="play" />
              </span>
              <span className="sk-video-caption">
                <span className="volt-dot" aria-hidden="true" />
                Khám phá hành trình · UTC+7
              </span>
            </button>
          </div>
        </div>
      </section>

      {/* 2. SKILENS ABOUT SECTION */}
      <section id="about" className="sk-about">
        <div className="wrap sk-about-container">
          <div className="sk-about-header">
            <ViewfinderTitle label="giới thiệu" variant="dark" />
          </div>

          <div className="sk-about-grid">
            <figure className="sk-about-photo">
              <div className="sk-photo-frame">
                <img
                  src="/hero-bus-bg.jpg"
                  alt="Xe khách hiện đại vận hành trên tuyến đường liên tỉnh"
                  loading="lazy"
                />
              </div>
              <figcaption className="sk-about-caption">
                Hành trình liên tỉnh hiện đại · Kết nối xuyên suốt
              </figcaption>
            </figure>

            <div className="sk-about-text-col">
              <p className="sk-reveal-statement">
                <strong>BusTrip</strong> đồng hành cùng mỗi chuyến xe liên tỉnh,
                giúp bạn tra cứu trọn vẹn lộ trình chuyến xe, giá niêm yết theo chặng và tình trạng ghế theo
                thời gian thực trên mọi cung đường đẹp nhất Việt Nam.
              </p>
            </div>

            <figure className="sk-about-photo">
              <div className="sk-photo-frame">
                <img
                  src="/images/skilens-station.jpg"
                  alt="Trạm xe buýt liên tỉnh hiện đại với khu vực đón trả khách thoáng sáng"
                  loading="lazy"
                />
              </div>
              <figcaption className="sk-about-caption">
                Trạm xe hiện đại · Đón trả đúng điểm
              </figcaption>
            </figure>

            <figure className="sk-about-photo">
              <div className="sk-photo-frame">
                <img
                  src="/images/skilens-mountain-pass.jpg"
                  alt="Xe khách di chuyển qua cung đường đèo núi rừng thông buổi sáng"
                  loading="lazy"
                />
              </div>
              <figcaption className="sk-about-caption">
                Mọi cung đường cảnh đẹp đều trong tầm mắt
              </figcaption>
            </figure>
          </div>
        </div>
      </section>

      {/* 3. SKILENS WORK / FEATURED ROUTES SHOWCASE */}
      <section id="work" className="sk-work">
        <div className="wrap sk-work-container">
          <div className="sk-work-header">
            <ViewfinderTitle label="tuyến & điểm phục vụ" variant="light" />
            <h2>Những Cung Đường Nổi Bật</h2>
            <p className="sk-work-sub">
              Khám phá hình ảnh thực tế của những cung đường đẹp trải dài khắp Việt Nam — chọn nhanh điểm phục vụ để bắt đầu tra cứu.
            </p>
          </div>

          {stops.length > 0 && (
            <div className="sk-stops-strip" aria-label="Danh mục điểm phục vụ hiện hành">
              <span className="sk-stops-strip-label tabular-value">
                <span className="volt-dot" aria-hidden="true" />
                {stops.length} điểm phục vụ hiện hành:
              </span>
              <div className="sk-stops-pills">
                {stops.map((s, idx) => (
                  <button
                    key={s.id}
                    type="button"
                    className="sk-stop-chip"
                    onClick={() => selectStopAsOrigin(s.id)}
                  >
                    <span className="sk-stop-chip-idx tabular-value">0{idx + 1}</span>
                    <span>{s.name}</span>
                    <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                  </button>
                ))}
              </div>
            </div>
          )}

          <div className="sk-work-grid">
            {featuredRoutes.map((item, idx) => {
              const linkedStop = stops[idx]
              return (
                <article
                  key={item.code}
                  className={`sk-work-card ${idx === 0 ? 'sk-work-card-wide' : ''}`}
                >
                  <button
                    type="button"
                    className="sk-work-card-btn"
                    onClick={() => linkedStop ? selectStopAsOrigin(linkedStop.id) : focusSearchForm()}
                  >
                    <div className="sk-work-media">
                      <img src={item.image} alt={item.alt} loading="lazy" />
                      <span className="sk-work-mask" aria-hidden="true" />
                      <span className="vf-corner vf-tl vf-card-tl" aria-hidden="true" />
                      <span className="vf-centre" aria-hidden="true" />
                      <span className="vf-corner vf-br vf-card-br" aria-hidden="true" />
                    </div>
                    <div className="sk-work-meta">
                      <span className="sk-work-code tabular-value">{item.code}</span>
                      <h3>{item.title}</h3>
                    </div>
                  </button>
                </article>
              )
            })}
          </div>
        </div>
      </section>

      {/* 4. SKILENS SERVICES SECTION */}
      <section id="services" className="sk-services">
        <div className="wrap">
          <div className="sk-section-top">
            <ViewfinderTitle label="dịch vụ tra cứu" variant="dark" />
            <h2>Tiện Ích Tra Cứu Trọn Vẹn Cho Mọi Hành Khách</h2>
          </div>

          <div className="sk-services-grid">
            {servicePackages.map(pkg => (
              <article className="sk-service-card" key={pkg.name}>
                <div className="sk-service-img-wrap">
                  <img src={pkg.image} alt={pkg.alt} loading="lazy" />
                  <span className="sk-service-tag tabular-value">{pkg.tag}</span>
                </div>
                <div className="sk-service-body">
                  <h3>{pkg.name}</h3>
                  <ul className="sk-service-list">
                    {pkg.points.map(point => (
                      <li key={point}>
                        <span className="sk-check-dot" aria-hidden="true">
                          <JourneyIcon name="check" />
                        </span>
                        <span>{point}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              </article>
            ))}
          </div>
        </div>
      </section>

      {/* 5. SKILENS TESTIMONIALS SECTION */}
      <section id="testimonial" className="sk-testimonials">
        <div className="wrap">
          <div className="sk-section-top">
            <ViewfinderTitle label="cảm nhận hành khách" variant="dark" />
            <h2>Trải Nghiệm Thực Tế Trên Mỗi Hành Trình</h2>
          </div>

          <div className="sk-testimonial-grid">
            {passengerTestimonials.map(item => (
              <article className="sk-testimonial-card" key={item.author}>
                <img src={item.image} alt="" className="sk-testimonial-bg" loading="lazy" aria-hidden="true" />
                <div className="sk-testimonial-frost">
                  <p>“{item.quote}”</p>
                  <div className="sk-testimonial-author">
                    <b>{item.author}</b>
                    <small>{item.route}</small>
                  </div>
                </div>
              </article>
            ))}
          </div>
        </div>
      </section>

      {/* 6. SKILENS CTA SECTION */}
      <section className="sk-cta">
        <div className="wrap">
          <div className="sk-cta-card">
            <img
              src="/images/skilens-sunset-cta.jpg"
              alt="Xe khách di chuyển trên tuyến đường núi lúc hoàng hôn"
              className="sk-cta-bg"
              loading="lazy"
            />
            <span className="sk-cta-overlay" aria-hidden="true" />
            <div className="sk-cta-content">
              <ViewfinderTitle label="tra cứu ngay" variant="light" />
              <h2>Sẵn Sàng Cho Chuyến Đi Tiếp Theo Của Bạn?</h2>
              <button type="button" className="sk-action sk-action-light" onClick={focusSearchForm}>
                <span>Tìm chuyến ngay</span>
                <span className="sk-action-icon" aria-hidden="true">
                  <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                </span>
              </button>
            </div>
          </div>
        </div>
      </section>

      {/* 7. SKILENS FAQ ACCORDION SECTION */}
      <section id="faq" className="sk-faq">
        <div className="wrap sk-faq-container">
          <div className="sk-faq-left">
            <ViewfinderTitle label="câu hỏi thường gặp" variant="dark" />
            <h2>Giải Đáp Nhanh Về Tra Cứu Chuyến Xe</h2>
          </div>

          <div className="sk-faq-list">
            {faqItems.map((item, idx) => {
              const isOpen = openFaqIndex === idx
              return (
                <article className={`sk-faq-item ${isOpen ? 'is-open' : ''}`} key={item.question}>
                  <button
                    type="button"
                    className="sk-faq-trigger"
                    aria-expanded={isOpen}
                    onClick={() => setOpenFaqIndex(isOpen ? -1 : idx)}
                  >
                    <span>{item.question}</span>
                    <span className="sk-faq-plus" aria-hidden="true">
                      <JourneyIcon name="plus" />
                    </span>
                  </button>
                  {isOpen && (
                    <div className="sk-faq-answer">
                      <p>{item.answer}</p>
                    </div>
                  )}
                </article>
              )
            })}
          </div>
        </div>
      </section>
    </>
  )
}

export function ResultsPage({ state, criteria, onNavigate, onSelectTrip, onPage, onRetry }: Navigation & {
  state: LoadState<TripSearchPage>
  criteria: SearchCriteria
  onSelectTrip: (trip: TripSearchItem) => void
  onPage: (page: number) => void
  onRetry: () => void
}) {
  const data = state.data
  return (
    <section className="page-section wrap page-enter">
      <JourneyProgress current={0} onNavigate={onNavigate} />
      <button type="button" className="back-link" onClick={() => onNavigate('home')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        Quay lại
      </button>

      <div className="results-heading">
        <div>
          <p className="section-kicker">KẾT QUẢ TÌM CHUYẾN</p>
          <h1>Chọn chuyến cho hành trình</h1>
          <p className="page-subtitle">Ngày lên xe: <strong className="tabular-value">{criteria.boardingDate}</strong> · Giờ Việt Nam</p>
        </div>
        {data && !state.loading && !state.error && (
          <div className="results-meta" role="status">
            <span className="results-count-pill tabular-value">
              <span className="status-dot" aria-hidden="true" />
              {data.totalElements} chuyến phù hợp
            </span>
          </div>
        )}
      </div>

      {state.loading ? (
        <Loading text="Đang tìm chuyến" />
      ) : state.error ? (
        <ErrorPanel error={state.error} onRetry={onRetry} onNavigate={onNavigate} />
      ) : data && (
        <>
          {data.items.length === 0 && (
            <div className="empty-state">
              <span className="state-icon" aria-hidden="true"><JourneyIcon name="search" /></span>
              <h2>Không có chuyến phù hợp</h2>
              <p>Hãy thử ngày hoặc điểm lên, xuống khác.</p>
              <button type="button" className="outline-button" onClick={() => onNavigate('home')}>
                Đổi tiêu chí tìm kiếm
              </button>
            </div>
          )}

          <div className="trip-list">
            {data.items.map(trip => (
              <article className="trip-card" key={trip.tripId}>
                <div className="trip-top">
                  <span className="operator-logo" aria-hidden="true"><JourneyIcon name="bus" /></span>
                  <div className="trip-route-meta">
                    <b className="clamp-2">{trip.route.name}</b>
                    <small>{trip.vehicleType}</small>
                  </div>
                  <span className="seat-count">Thông tin chuyến hiện hành</span>
                </div>

                <div className="trip-timing">
                  <div className="timing-point">
                    <b className="tabular-value">{time(trip.boardingTime)}</b>
                    <span className="stop-name clamp-2">{trip.fromStop.name}</span>
                    <small className="tabular-value">{fullTime(trip.boardingTime)}</small>
                  </div>

                  <div className="duration" aria-hidden="true">
                    <span>Giờ lên / xuống</span>
                    <div className="duration-rail" />
                  </div>

                  <div className="timing-point timing-end">
                    <b className="tabular-value">{time(trip.alightingTime)}</b>
                    <span className="stop-name clamp-2">{trip.toStop.name}</span>
                    <small className="tabular-value">{fullTime(trip.alightingTime)}</small>
                  </div>

                  <div className="trip-price">
                    <b className="tabular-value">{money(trip.fareAmountVnd)}</b>
                    <small>đoạn đã chọn</small>
                  </div>
                </div>

                <div className="trip-bottom">
                  <span className="cutoff-meta">
                    <JourneyIcon name="clock" />
                    <span>Đóng bán: <strong className="tabular-value">{fullTime(trip.bookingClosesAt)}</strong></span>
                  </span>
                  <button type="button" className="sk-action sk-action-dark" onClick={() => onSelectTrip(trip)}>
                    <span>Xem chi tiết</span>
                    <span className="sk-action-icon" aria-hidden="true">
                      <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                    </span>
                  </button>
                </div>
              </article>
            ))}
          </div>

          {data.totalPages > 0 && (
            <nav className="search-pagination" aria-label="Phân trang">
              <button type="button" className="outline-button" disabled={data.page === 0} onClick={() => onPage(data.page - 1)}>
                Trang trước
              </button>
              <span className="pagination-status tabular-value">Trang {data.page + 1}/{data.totalPages}</span>
              <button type="button" className="outline-button" disabled={data.page + 1 >= data.totalPages} onClick={() => onPage(data.page + 1)}>
                Trang sau
              </button>
            </nav>
          )}
        </>
      )}
    </section>
  )
}

export function DetailsPage({ state, onNavigate, onRetry, onOpenSeats }: Navigation & {
  state: LoadState<TripDetails>
  onRetry: () => void
  onOpenSeats: () => void
}) {
  const data = state.data
  const segment = data?.selectedSegment
  const name = (id: string) => data?.stops.find(s => s.stop.id === id)?.stop.name ?? id
  const canContinue = Boolean(data?.bookingEligibility.allowed && segment && segment.fareAmountVnd !== null)

  return (
    <section className="page-section wrap page-enter">
      <JourneyProgress current={1} onNavigate={onNavigate} />
      <button type="button" className="back-link" onClick={() => onNavigate('results')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        Quay lại
      </button>

      {state.loading ? (
        <Loading text="Đang tải chi tiết chuyến" />
      ) : state.error ? (
        <ErrorPanel error={state.error} onRetry={onRetry} onNavigate={onNavigate} />
      ) : data && (
        <>
          <div className="detail-heading">
            <div>
              <p className="section-kicker">CHI TIẾT CHUYẾN</p>
              <h1>{data.route?.name ?? 'Thông tin tuyến chưa có'}</h1>
              <p className="page-subtitle">
                {segment ? `${name(segment.fromStopId)} → ${name(segment.toStopId)}` : 'Chưa xác minh được đoạn đã chọn'}
              </p>
            </div>
            <span className={canContinue ? 'status-pill' : 'status-pill status-blocked'}>
              <span className="status-dot" aria-hidden="true" />
              {canContinue ? 'Đang mở bán' : 'Không thể tiếp tục'}
            </span>
          </div>

          <div className="detail-grid">
            <div className="detail-main">
              <article className="panel route-panel">
                <div className="panel-heading">
                  <h2>Các điểm dừng theo thứ tự</h2>
                  <span className="panel-tag">{data.status}</span>
                </div>
                <div className="route-timeline">
                  {data.stops.map((s, idx) => {
                    const isBoarding = segment?.fromStopId === s.stop.id
                    const isAlighting = segment?.toStopId === s.stop.id
                    const isLast = idx === data.stops.length - 1
                    const markerClass = isBoarding
                      ? 'stop-marker marker-boarding'
                      : isAlighting
                        ? 'stop-marker marker-alighting'
                        : isLast
                          ? 'stop-marker end-marker'
                          : 'stop-marker start-marker'
                    return (
                      <div
                        className={`route-stop ${isBoarding ? 'route-stop-boarding' : isAlighting ? 'route-stop-alighting' : ''}`}
                        key={s.stop.id}
                      >
                        <span className={markerClass} aria-hidden="true" />
                        <div className="route-stop-body">
                          <div className="route-stop-top">
                            <small className="tabular-value">ĐIỂM DỪNG {s.index + 1}</small>
                            {isBoarding && <span className="stop-role-tag tag-boarding">Điểm đón</span>}
                            {isAlighting && <span className="stop-role-tag tag-alighting">Điểm trả</span>}
                          </div>
                          <b>{s.stop.name}</b>
                          <div className="route-stop-times">
                            <span>Đến: <strong className="tabular-value">{s.plannedArrivalTime ? fullTime(s.plannedArrivalTime) : 'Chưa có giờ'}</strong></span>
                            <span>Rời: <strong className="tabular-value">{s.plannedDepartureTime ? fullTime(s.plannedDepartureTime) : 'Chưa có giờ'}</strong></span>
                          </div>
                        </div>
                      </div>
                    )
                  })}
                  {!data.stops.length && <p className="muted-empty">Chưa có dữ liệu điểm dừng.</p>}
                </div>
              </article>

              <article className="panel vehicle-panel">
                <span className="vehicle-icon" aria-hidden="true"><JourneyIcon name="bus" /></span>
                <div className="vehicle-copy">
                  <h2>{data.vehicle?.vehicleType ?? 'Chưa có thông tin xe'}</h2>
                  <p>
                    {data.vehicle?.seatLayoutId ? (
                      <>Sơ đồ: <code className="inline-code">{data.vehicle.seatLayoutId}</code></>
                    ) : 'Chưa có sơ đồ ghế'}
                  </p>
                </div>
              </article>

              <article className="panel info-panel">
                <h2>Thông tin chuyến xe</h2>
                <p>{data.description ?? 'Mô tả tùy chọn chưa được cung cấp.'}</p>
              </article>

              {data.legFares.length > 0 && (
                <article className="panel info-panel">
                  <h2>Giá các chặng liên tiếp</h2>
                  <ul className="leg-fare-list">
                    {data.legFares.map(f => (
                      <li key={`${f.fromStopId}/${f.toStopId}`}>
                        <span>{name(f.fromStopId)} → {name(f.toStopId)}</span>
                        <b className="tabular-value">{money(f.fareAmountVnd)}</b>
                      </li>
                    ))}
                  </ul>
                </article>
              )}
            </div>

            <aside className={`panel fare-panel ${canContinue ? 'summary-ready' : 'summary-blocked'}`}>
              <p className="section-kicker">GIÁ CHẶNG ĐÃ CHỌN</p>
              <h2 className="tabular-value">{money(segment?.fareAmountVnd ?? null)}</h2>
              <div className="fare-divider" />
              <div className="fare-line">
                <span>Giờ lên / xuống</span>
                <b className="tabular-value">{time(segment?.boardingTime ?? null)} – {time(segment?.alightingTime ?? null)}</b>
              </div>
              <div className="fare-line">
                <span>Đóng bán</span>
                <b className="tabular-value">{data.bookingClosesAt ? fullTime(data.bookingClosesAt) : 'Chưa xác định'}</b>
              </div>
              {!segment && <p className="eligibility-message">Hãy quay lại tìm kiếm để chọn đoạn hợp lệ.</p>}
              {!data.bookingEligibility.allowed && (
                <p className="eligibility-message">
                  {data.bookingEligibility.reasons.map(r => reasonLabels[r] ?? r).join(' ')}
                </p>
              )}
              <button type="button" className="sk-action sk-action-dark full-button" disabled={!canContinue} onClick={onOpenSeats}>
                <span>Xem tình trạng ghế</span>
                <span className="sk-action-icon" aria-hidden="true">
                  <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                </span>
              </button>
              <small className="fare-footnote">Xem sơ đồ ghế chưa tạo giữ chỗ.</small>
            </aside>
          </div>
        </>
      )}
    </section>
  )
}

export function SeatsPage({
  selection,
  onNavigate,
  onContinueToHold,
}: Navigation & {
  selection: SeatSelection
  onContinueToHold?: (seats: SelectedSeatDraft[], availability: SeatAvailability) => void
}) {
  const [selectedIds, setSelectedIds] = useState<string[]>([])
  const [droppedNotice, setDroppedNotice] = useState<string | null>(null)
  const [limitNotice, setLimitNotice] = useState<string | null>(null)

  const handleFreshAvailability = useCallback((fresh: SeatAvailability) => {
    const freeIds = new Set(
      fresh.seats.filter(s => s.status === 'FREE').map(s => s.physicalSeatId),
    )
    setSelectedIds(current => {
      const next = current.filter(id => freeIds.has(id))
      if (next.length < current.length) {
        setDroppedNotice('Một số ghế bạn chọn không còn trống và đã được bỏ chọn.')
      }
      return next.length === current.length ? current : next
    })
  }, [])

  const state = useSeatAvailability(selection, { onFreshData: handleFreshAvailability })
  const data = state.data
  const statuses = new Map(data?.seats.map(s => [s.physicalSeatId, s]))
  const decks = [...new Set(data?.layout.seats.map(s => s.deck) ?? [])].sort((a, b) => a - b)
  // A rejection the user cannot retry away (409 not bookable/incomplete, 404, 400/422): show the reason
  // and the way out instead of a seat map. Transient failures keep the map with every seat UNKNOWN.
  const blocked = state.error !== null && describeError(state.error).action !== 'retry'
  const soldOut = !!data && !state.stale && !state.error && data.seats.length > 0 && data.seats.every(s => s.status === 'UNAVAILABLE')
  const freeCount = data ? data.seats.filter(s => s.status === 'FREE').length : 0

  function toggleSeat(physicalSeatId: string) {
    setLimitNotice(null)
    setDroppedNotice(null)
    setSelectedIds(current => {
      if (current.includes(physicalSeatId)) {
        return current.filter(id => id !== physicalSeatId)
      }
      if (current.length >= MAX_BOOKING_SEATS) {
        setLimitNotice(`Mỗi lần giữ ghế chỉ chọn tối đa ${MAX_BOOKING_SEATS} ghế.`)
        return current
      }
      return [...current, physicalSeatId]
    })
  }

  function handleContinue() {
    if (!onContinueToHold || !data || state.stale || state.loading || selectedIds.length === 0) return
    const layoutMap = new Map(data.layout.seats.map(s => [s.physicalSeatId, s]))
    const picked: SelectedSeatDraft[] = selectedIds
      .map(id => layoutMap.get(id))
      .filter((seat): seat is NonNullable<typeof seat> => Boolean(seat))
      .map(seat => ({
        physicalSeatId: seat.physicalSeatId,
        label: seat.label,
        deck: seat.deck,
        travellerName: '',
      }))
    if (picked.length > 0) {
      onContinueToHold(picked, data)
    }
  }

  return (
    <section className="page-section wrap page-enter">
      <JourneyProgress current={2} onNavigate={onNavigate} />
      <button type="button" className="back-link" onClick={() => onNavigate('details')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        Quay lại
      </button>

      <div className="detail-heading">
        <div>
          <p className="section-kicker">
            {onContinueToHold ? 'XEM GHẾ · CHỌN ĐỂ GIỮ CHỖ' : 'XEM SƠ ĐỒ GHẾ · CHƯA TẠO GIỮ CHỖ'}
          </p>
          <h1>Tình trạng ghế theo chặng</h1>
          <p className="page-subtitle">Trạng thái được xác minh lại định kỳ và khi hết hạn giữ chỗ.</p>
        </div>
      </div>

      {state.error && (
        <ErrorPanel
          error={state.error}
          onRetry={state.refresh}
          onNavigate={onNavigate}
          onDetails={() => onNavigate('details')}
        />
      )}
      {state.loading && !data && <Loading text="Đang tải tình trạng ghế" />}
      {state.stale && data && !blocked && (
        <p className="state-message" role="status">
          <JourneyIcon name="info" />
          <span>Đang xác minh lại. Không có ghế nào được xem là trống từ dữ liệu cũ.</span>
        </p>
      )}
      {droppedNotice && (
        <p className="state-message" role="status">
          <JourneyIcon name="info" />
          <span>{droppedNotice}</span>
        </p>
      )}
      {limitNotice && <p className="form-notice" role="alert">{limitNotice}</p>}
      {soldOut && (
        <div className="empty-state sold-out-state" role="status">
          <span className="state-icon" aria-hidden="true"><JourneyIcon name="seat" /></span>
          <h2>Đoạn này đã hết ghế trống</h2>
          <p>Tất cả ghế trên đoạn đã chọn đều không khả dụng. Hãy chọn chuyến khác hoặc đổi điểm đón, điểm trả.</p>
          <div className="error-actions">
            <button type="button" className="outline-button" onClick={() => onNavigate('results')}>Chọn chuyến khác</button>
            <button type="button" className="outline-button" onClick={() => onNavigate('home')}>Đổi điểm đón, điểm trả</button>
          </div>
        </div>
      )}

      {data && !blocked && (
        <div className="seat-layout">
          <div className="panel seat-panel">
            <div className="seat-legend" aria-label="Chú giải tình trạng ghế">
              <span className="legend-item"><i className="legend-free" aria-hidden="true" />Còn trống</span>
              <span className="legend-item"><i className="legend-taken" aria-hidden="true" />Không khả dụng</span>
              <span className="legend-item"><i className="legend-unknown" aria-hidden="true" />Chưa xác minh</span>
            </div>

            <div className="deck-stack">
              {decks.map(deck => {
                const seats = data.layout.seats.filter(s => s.deck === deck)
                const colCount = Math.max(...seats.map(s => s.column)) + 1
                return (
                  <div className="bus-map" key={deck}>
                    <div className="driver-label">
                      <h2>Tầng {deck + 1}</h2>
                      <span className="driver-front" aria-hidden="true">
                        <JourneyIcon name="steering" />
                        <small>Đầu xe</small>
                      </span>
                    </div>
                    <div
                      className="seat-grid"
                      style={{ gridTemplateColumns: `repeat(${colCount}, minmax(0, 1fr))` }}
                    >
                      {seats.map(seat => {
                        const status = state.stale ? 'UNKNOWN' : statuses.get(seat.physicalSeatId)?.status ?? 'UNKNOWN'
                        const label = status === 'FREE' ? 'Còn trống' : status === 'UNAVAILABLE' ? 'Không khả dụng' : 'Chưa xác minh'
                        const expiry = !state.stale ? statuses.get(seat.physicalSeatId)?.expiresAt : null
                        const isSelected = selectedIds.includes(seat.physicalSeatId)
                        return (
                          <div
                            className="seat-cell"
                            key={seat.physicalSeatId}
                            style={{ gridRow: seat.row + 1, gridColumn: seat.column + 1 }}
                          >
                            <div
                              role="img"
                              aria-label={`Ghế ${seat.label}: ${label}`}
                              className={`seat seat-${status.toLowerCase()}${isSelected ? ' seat-selected' : ''}`}
                            >
                              <JourneyIcon name="seat" />
                              <b>{seat.label}</b>
                              <small>{label}</small>
                            </div>
                            {onContinueToHold && status === 'FREE' && (
                              <button
                                type="button"
                                className={isSelected ? 'seat-pick-btn seat-pick-active' : 'seat-pick-btn'}
                                aria-pressed={isSelected}
                                onClick={() => toggleSeat(seat.physicalSeatId)}
                              >
                                {isSelected ? `Đã chọn ${seat.label}` : `Chọn ghế ${seat.label}`}
                              </button>
                            )}
                            {expiry && <small className="seat-expiry tabular-value">Giữ đến {fullTime(expiry)}</small>}
                          </div>
                        )
                      })}
                    </div>
                    <div className="rear-label" aria-hidden="true">Cuối xe</div>
                  </div>
                )
              })}
            </div>

            <div className="seat-bottom">
              <span className="seat-updated">
                <JourneyIcon name="clock" />
                <span>Cập nhật: <strong className="tabular-value">{fullTime(data.serverTime)}</strong></span>
              </span>
              <button type="button" className="outline-button" disabled={state.loading} onClick={state.refresh}>
                <JourneyIcon name="refresh" />
                {state.loading ? 'Đang tải lại…' : 'Làm mới tình trạng ghế'}
              </button>
            </div>
          </div>

          <aside className="panel seat-summary">
            <p className="section-kicker">Tóm tắt tình trạng</p>
            <h2>Thông tin tra cứu</h2>
            <div className={`seat-count-highlight tabular-value ${state.stale ? 'highlight-unknown' : freeCount > 0 ? 'highlight-free' : 'highlight-taken'}`}>
              <b>{state.stale ? 'Chưa xác minh' : `${freeCount} ghế còn trống`}</b>
            </div>
            <div className="fare-divider" />
            <div className="fare-line">
              <span>Đóng bán</span>
              <b className="tabular-value">{fullTime(data.bookingClosesAt)}</b>
            </div>
            {onContinueToHold && (
              <div className="seat-handoff-box">
                <p className="seat-picked-count tabular-value">
                  <b>Đã chọn: {selectedIds.length}/{MAX_BOOKING_SEATS} ghế</b>
                </p>
                <button
                  type="button"
                  className="sk-action sk-action-dark full-button"
                  disabled={selectedIds.length === 0 || state.stale || state.loading}
                  onClick={handleContinue}
                >
                  <span>Tiếp tục giữ ghế</span>
                  <span className="sk-action-icon" aria-hidden="true">
                    <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
                  </span>
                </button>
              </div>
            )}
            <p className="read-only-note">
              Xem sơ đồ ghế chưa tạo Booking hoặc giữ chỗ. Ghế chỉ được giữ sau khi bạn xác nhận ở bước P08.
            </p>
          </aside>
        </div>
      )}
    </section>
  )
}
