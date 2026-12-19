import com.kms.katalon.core.webui.keyword.WebUiBuiltInKeywords as WebUI

import ctms.StaffUi
import internal.GlobalVariable

// UC-S03 basic flow with C01: valid Ticket of a Confirmed Booking on a Scheduled Trip. Staff reviews traveller,
// seat and boarding Stop, confirms, and only this Ticket becomes Checked In.
try {
	StaffUi.loginAsStaff()
	StaffUi.openCheckInForTrip(GlobalVariable.s03TripId as String)
	StaffUi.checkTicket(GlobalVariable.s03ValidTicket as String)
	StaffUi.verifyReview(GlobalVariable.s03ValidTraveller as String, GlobalVariable.s03ValidSeat as String,
		GlobalVariable.s03BoardingStopName as String)
	StaffUi.confirmCheckIn()
	StaffUi.verifyFeedback('status', 'Đã check-in', 'Các vé khác của Booking giữ nguyên trạng thái')
	WebUI.verifyElementPresent(StaffUi.xpath("//aside//button[normalize-space()='Soát vé tiếp theo']"), 10)
} finally {
	StaffUi.close()
}
