import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.JourneyUi

// UC-P07: day Trip (09:00) A -> B. Fixture: A2 Confirmed A-B, B1 Confirmed A-C block A-B; B2 hold is B-C only; C1 expired; C2 cancelled.
try {
	JourneyUi.openHome()
	JourneyUi.search('Demo Stop A', 'Demo Stop B', JourneyUi.boardingDate())
	JourneyUi.verifyResultCount(2)
	JourneyUi.openSeatsForTripBoardingAt('09:00')
	WebUI.verifyEqual(WebUI.findWebElements(JourneyUi.css("div.seat[role='img']"), 10).size(), 6)
	JourneyUi.verifySeat('A1', 'Còn trống')
	JourneyUi.verifySeat('A2', 'Không khả dụng')
	JourneyUi.verifySeat('B1', 'Không khả dụng')
	JourneyUi.verifySeat('B2', 'Còn trống')
	JourneyUi.verifySeat('C1', 'Còn trống')
	JourneyUi.verifySeat('C2', 'Còn trống')
	// #37 moved the count from <p> into <div class="seat-count-highlight"><b>; match the visible text either way.
	WebUI.verifyElementPresent(JourneyUi.xpath("//aside//*[self::p or self::b][normalize-space()='4 ghế còn trống']"), 10)
} finally {
	JourneyUi.close()
}
