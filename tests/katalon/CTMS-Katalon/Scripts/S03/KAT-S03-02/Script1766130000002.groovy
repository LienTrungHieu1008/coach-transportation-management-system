import ctms.StaffUi
import internal.GlobalVariable

// UC-S03 A3: the Ticket was already checked in (by setup/s03_setup.py through the S03 API). C01 rejects it with
// 409 ALREADY_CHECKED_IN; the screen shows the existing check-in time and offers no confirmation.
try {
	StaffUi.loginAsStaff()
	StaffUi.openCheckInForTrip(GlobalVariable.s03TripId as String)
	StaffUi.checkTicket((GlobalVariable.s03CheckedInTicket as String).toLowerCase())
	StaffUi.verifyFeedback('alert', 'Vé đã được check-in', 'Vé này đã check-in lúc')
	StaffUi.verifyFeedback('alert', 'Vé đã được check-in', 'Không ghi nhận lần thứ hai')
	StaffUi.verifyNoConfirmButton()
} finally {
	StaffUi.close()
}
