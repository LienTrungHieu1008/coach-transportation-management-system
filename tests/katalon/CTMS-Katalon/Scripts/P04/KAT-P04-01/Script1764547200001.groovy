import static com.kms.katalon.core.testobject.ObjectRepository.findTestObject

import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.JourneyUi

// UC-P04: Demo Stop A -> Demo Stop C on D. Expected per PA4 fixture: day Trip 09:00 and overnight Trip 22:30, 250.000đ each.
try {
	JourneyUi.openHome()
	JourneyUi.search('Demo Stop A', 'Demo Stop C', JourneyUi.boardingDate())
	JourneyUi.verifyResultCount(2)
	WebUI.verifyElementPresent(JourneyUi.xpath("//article[contains(@class,'trip-card')][1]//div[contains(@class,'trip-timing')]/div[1]/b[normalize-space()='09:00']"), 10)
	WebUI.verifyElementPresent(JourneyUi.xpath("//article[contains(@class,'trip-card')][2]//div[contains(@class,'trip-timing')]/div[1]/b[normalize-space()='22:30']"), 10)
	int priced = WebUI.findWebElements(JourneyUi.xpath("//article[contains(@class,'trip-card')]//div[contains(@class,'trip-price')]/b[normalize-space()='250.000đ']"), 10).size()
	WebUI.verifyEqual(priced, 2)
} finally {
	JourneyUi.close()
}
