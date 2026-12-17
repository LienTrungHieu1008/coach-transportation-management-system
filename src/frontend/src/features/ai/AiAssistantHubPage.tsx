import { useState } from 'react'
import type { SelectedTripSummary } from '../journey/useJourneyState'
import { AiCustomerSupportPage } from './AiCustomerSupportPage'
import { AiTripAssistantPage } from './AiTripAssistantPage'

type AiAssistantHubPageProps = {
  onSelectTrip: (trip: SelectedTripSummary) => void
  onOpenManualSearch: () => void
}

export function AiAssistantHubPage({
  onSelectTrip,
  onOpenManualSearch,
}: AiAssistantHubPageProps) {
  const [activeTab, setActiveTab] = useState<'trip-suggestion' | 'customer-support'>('trip-suggestion')

  return (
    <div>
      <div className="page-section" style={{ minHeight: 'auto', marginBottom: 0 }}>
        <div className="support-actions" role="tablist" aria-label="Chế độ Trợ lý AI">
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === 'trip-suggestion'}
            className={activeTab === 'trip-suggestion' ? 'primary-button' : 'outline-button'}
            onClick={() => setActiveTab('trip-suggestion')}
          >
            Gợi ý chuyến (UC-P11)
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === 'customer-support'}
            className={activeTab === 'customer-support' ? 'primary-button' : 'outline-button'}
            onClick={() => setActiveTab('customer-support')}
          >
            Hỗ trợ khách hàng (UC-P12)
          </button>
        </div>
      </div>
      {activeTab === 'trip-suggestion' ? (
        <AiTripAssistantPage
          onSelectTrip={onSelectTrip}
          onOpenManualSearch={onOpenManualSearch}
        />
      ) : (
        <AiCustomerSupportPage />
      )}
    </div>
  )
}
