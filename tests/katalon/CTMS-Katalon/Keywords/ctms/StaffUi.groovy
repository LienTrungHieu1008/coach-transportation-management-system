package ctms

import org.openqa.selenium.By

import com.kms.katalon.core.annotation.Keyword
import com.kms.katalon.core.model.FailureHandling
import com.kms.katalon.core.testobject.TestObject
import com.kms.katalon.core.webui.driver.DriverFactory
import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import internal.GlobalVariable

/**
 * Staff steps for #staff-checkin (UC-S03 with C01). Data comes from profile `local`, written by
 * setup/s03_setup.py on a disposable stack; the Staff password is never committed.
 */
class StaffUi {
	static final int WAIT = 15

	static TestObject css(String selector) {
		return JourneyUi.css(selector)
	}

	static TestObject xpath(String expression) {
		return JourneyUi.xpath(expression)
	}

	static String text(String literal) {
		// Vietnamese messages contain no apostrophes, so a plain XPath literal is enough.
		return "'${literal}'"
	}

	@Keyword
	static void loginAsStaff() {
		WebUI.openBrowser('')
		WebUI.setViewPortSize(1280, 900)
		WebUI.navigateToUrl("${GlobalVariable.baseUrl}/#login")
		WebUI.waitForElementVisible(css('#auth-email'), WAIT)
		WebUI.setText(css('#auth-email'), GlobalVariable.staffEmail as String)
		// Raw WebDriver call: Katalon keywords would write the test password into the report logs.
		DriverFactory.getWebDriver().findElement(By.id('auth-password')).sendKeys(GlobalVariable.staffPassword as String)
		WebUI.click(xpath("//form//button[@type='submit' and normalize-space()='Đăng nhập']"))
		WebUI.waitForElementVisible(xpath("//button[normalize-space()='Đăng xuất']"), WAIT)
	}

	/**
	 * Opens Soát vé, switches to the S03 tab and picks the Trip in the embedded Trip picker (since #78 there is no
	 * manual Trip-ID field). The picker filters by date; the profile Trip departs on D = JourneyUi.boardingDate().
	 */
	@Keyword
	static void openCheckInForTrip(String tripId) {
		WebUI.navigateToUrl("${GlobalVariable.baseUrl}/#staff-checkin")
		TestObject tab = css('#staff-ci-tab-checkin')
		WebUI.waitForElementClickable(tab, WAIT)
		WebUI.click(tab)
		WebUI.waitForElementVisible(css('#s01-from'), WAIT)
		String day = JourneyUi.boardingDate()
		JourneyUi.setInputValue('s01-to', day)
		JourneyUi.setInputValue('s01-from', day)
		TestObject apply = xpath("//button[@type='submit' and normalize-space()='Áp dụng bộ lọc']")
		TestObject pick = xpath("//*[@data-trip-id='${tripId}']//button[contains(@class,'staff-departures-select')]")
		WebUI.click(apply)
		if (!WebUI.waitForElementClickable(pick, 5, FailureHandling.OPTIONAL)) {
			WebUI.click(apply)
		}
		WebUI.waitForElementClickable(pick, WAIT)
		WebUI.click(pick)
		WebUI.waitForElementVisible(xpath("//*[@data-trip-id='${tripId}']//button[normalize-space()='✓ Đã chọn']"), WAIT)
		WebUI.waitForElementVisible(css('#s03-code'), WAIT)
	}

	/** C01 before review: enters a Ticket code and presses "Kiểm tra vé". */
	@Keyword
	static void checkTicket(String ticketCode) {
		WebUI.setText(css('#s03-code'), ticketCode)
		WebUI.click(xpath("//form//button[normalize-space()='Kiểm tra vé']"))
	}

	@Keyword
	static void verifyReview(String travellerName, String seatCode, String boardingStopName) {
		WebUI.waitForElementVisible(xpath("//aside//h2[normalize-space()=${text(travellerName)}]"), WAIT)
		WebUI.verifyElementPresent(xpath("//aside//div[contains(@class,'staff-ci-seat')]/strong[normalize-space()=${text(seatCode)}]"), WAIT)
		WebUI.verifyElementPresent(xpath("//aside//dd/strong[normalize-space()=${text(boardingStopName)}]"), WAIT)
		WebUI.verifyElementClickable(xpath("//aside//button[normalize-space()='Xác nhận check-in']"))
	}

	@Keyword
	static void confirmCheckIn() {
		WebUI.click(xpath("//aside//button[normalize-space()='Xác nhận check-in']"))
	}

	/** Feedback in the review panel: role=status (success/declined) or role=alert (rejection). */
	@Keyword
	static void verifyFeedback(String role, String title, String detailPart) {
		String box = "//aside//*[@role='${role}'][.//h3[normalize-space()=${text(title)}]]"
		WebUI.waitForElementVisible(xpath(box), WAIT)
		WebUI.verifyElementPresent(xpath("${box}//p[contains(normalize-space(), ${text(detailPart)})]"), WAIT)
	}

	@Keyword
	static void verifyNoConfirmButton() {
		WebUI.verifyElementNotPresent(xpath("//aside//button[normalize-space()='Xác nhận check-in']"), 2)
	}

	@Keyword
	static void close() {
		WebUI.closeBrowser()
	}
}
