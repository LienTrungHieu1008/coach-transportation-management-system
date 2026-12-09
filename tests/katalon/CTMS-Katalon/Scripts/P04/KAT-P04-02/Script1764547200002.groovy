import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.JourneyUi

// UC-P04 negative: the form rejects identical boarding and alighting Stops before calling the search API.
try {
	JourneyUi.openHome()
	JourneyUi.search('Demo Stop A', 'Demo Stop A', JourneyUi.boardingDate())
	WebUI.verifyElementVisible(JourneyUi.xpath("//p[@role='alert' and normalize-space()='Điểm đón và điểm trả phải khác nhau.']"))
	WebUI.verifyElementNotPresent(JourneyUi.css('article.trip-card'), 3)
	WebUI.verifyElementNotPresent(JourneyUi.xpath("//h1[normalize-space()='Chọn chuyến cho hành trình']"), 3)
} finally {
	JourneyUi.close()
}
