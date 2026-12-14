package ctms

import java.time.LocalDate
import java.time.ZoneId

import com.kms.katalon.core.annotation.Keyword
import com.kms.katalon.core.testobject.ConditionType
import com.kms.katalon.core.testobject.TestObject
import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import internal.GlobalVariable

/**
 * Shared steps for the public journey UI (JourneyPages.tsx). Locators use ids, roles and visible
 * Vietnamese text that the UC screens already expose; no test-only attributes were added to the app.
 */
class JourneyUi {
	static final int WAIT = 15

	static TestObject css(String selector) {
		TestObject object = new TestObject(selector)
		object.addProperty('css', ConditionType.EQUALS, selector)
		return object
	}

	static TestObject xpath(String expression) {
		TestObject object = new TestObject(expression)
		object.addProperty('xpath', ConditionType.EQUALS, expression)
		return object
	}

	/** D for the seeded fixture: profile value, otherwise tomorrow in Vietnam time. */
	@Keyword
	static String boardingDate() {
		String configured = GlobalVariable.boardingDate as String
		if (configured != null && !configured.trim().isEmpty()) {
			return configured.trim()
		}
		return LocalDate.now(ZoneId.of('Asia/Ho_Chi_Minh')).plusDays(1).toString()
	}

	@Keyword
	static void openHome() {
		WebUI.openBrowser('')
		WebUI.setViewPortSize(1280, 900)
		WebUI.navigateToUrl(GlobalVariable.baseUrl as String)
		// The Stop catalogue loads from GET /api/v1/stops before the selects are enabled.
		WebUI.waitForElementClickable(css('#from-stop'), WAIT)
		WebUI.waitForElementPresent(xpath("//select[@id='from-stop']/option[normalize-space()='Demo Stop A']"), WAIT)
	}

	@Keyword
	static void search(String fromStopName, String toStopName, String isoDate) {
		WebUI.selectOptionByLabel(css('#from-stop'), fromStopName, false)
		WebUI.selectOptionByLabel(css('#to-stop'), toStopName, false)
		setDate(isoDate)
		WebUI.click(xpath("//form//button[contains(normalize-space(), 'Tìm chuyến')]"))
	}

	/** Sets the native date input through React's value setter so typing does not depend on OS locale. */
	static void setDate(String isoDate) {
		WebUI.executeJavaScript('''
			const input = document.getElementById('boarding-date');
			const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
			setter.call(input, arguments[0]);
			input.dispatchEvent(new Event('input', { bubbles: true }));
			input.dispatchEvent(new Event('change', { bubbles: true }));
		''', [isoDate])
		WebUI.verifyElementAttributeValue(css('#boarding-date'), 'value', isoDate, WAIT)
	}

	@Keyword
	static void verifyResultCount(int count) {
		WebUI.waitForElementVisible(xpath("//p[@role='status' and normalize-space()='${count} chuyến phù hợp']"), WAIT)
		int cards = WebUI.findWebElements(css('article.trip-card'), WAIT).size()
		WebUI.verifyEqual(cards, count)
	}

	/** Opens details of the result card whose boarding time is HH:mm, then the seat map. */
	@Keyword
	static void openSeatsForTripBoardingAt(String boardingTime) {
		WebUI.click(xpath("//article[contains(@class,'trip-card')][.//div[contains(@class,'trip-timing')]/div[1]/b[normalize-space()='${boardingTime}']]//button[contains(normalize-space(),'Xem chi tiết')]"))
		TestObject seatsButton = xpath("//button[contains(normalize-space(),'Xem tình trạng ghế')]")
		WebUI.waitForElementClickable(seatsButton, WAIT)
		WebUI.click(seatsButton)
		WebUI.waitForElementVisible(xpath("//h1[normalize-space()='Tình trạng ghế theo chặng']"), WAIT)
		WebUI.waitForElementPresent(css("div.seat[role='img']"), WAIT)
	}

	/** Seat state as rendered for screen readers: "Ghế A1: Còn trống" / "Không khả dụng". */
	@Keyword
	static void verifySeat(String seatLabel, String stateText) {
		WebUI.verifyElementPresent(css("div.seat[role='img'][aria-label='Ghế ${seatLabel}: ${stateText}']"), WAIT)
	}

	@Keyword
	static void close() {
		WebUI.closeBrowser()
	}
}
