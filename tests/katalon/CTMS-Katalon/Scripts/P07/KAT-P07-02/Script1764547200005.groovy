import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.JourneyUi

// UC-P07 Segment boundary: day Trip (Stop B 11:00) B -> C. A2 (A-B) does not overlap B-C; B1 (A-C) does.
// B2 depends on hold expiry time, so it is intentionally not asserted here.
try {
	JourneyUi.openHome()
	JourneyUi.search('Demo Stop B', 'Demo Stop C', JourneyUi.boardingDate())
	JourneyUi.verifyResultCount(1)
	JourneyUi.openSeatsForTripBoardingAt('11:00')
	WebUI.verifyEqual(WebUI.findWebElements(JourneyUi.css("div.seat[role='img']"), 10).size(), 6)
	JourneyUi.verifySeat('A1', 'Còn trống')
	JourneyUi.verifySeat('A2', 'Còn trống')
	JourneyUi.verifySeat('B1', 'Không khả dụng')
	JourneyUi.verifySeat('C1', 'Còn trống')
	JourneyUi.verifySeat('C2', 'Còn trống')
} finally {
	JourneyUi.close()
}
