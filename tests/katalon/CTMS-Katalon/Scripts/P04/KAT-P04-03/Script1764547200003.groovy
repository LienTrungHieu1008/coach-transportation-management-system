import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.JourneyUi

// UC-P04 negative: C -> A is a reversed Segment; backend answers 422 INVALID_SEGMENT and the UI must not show an empty result.
try {
	JourneyUi.openHome()
	JourneyUi.search('Demo Stop C', 'Demo Stop A', JourneyUi.boardingDate())
	WebUI.waitForElementVisible(JourneyUi.xpath("//div[@role='alert']//h2[normalize-space()='Đoạn đường chưa hợp lệ']"), 15)
	WebUI.verifyElementPresent(JourneyUi.xpath("//button[normalize-space()='Sửa tiêu chí tìm kiếm']"), 5)
	WebUI.verifyElementNotPresent(JourneyUi.xpath("//p[@role='status' and contains(normalize-space(),'chuyến phù hợp')]"), 3)
} finally {
	JourneyUi.close()
}
