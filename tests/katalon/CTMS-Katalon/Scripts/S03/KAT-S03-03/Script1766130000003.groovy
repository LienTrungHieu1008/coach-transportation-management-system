import ctms.StaffUi
import internal.GlobalVariable

// UC-S03 A4/A2: invalid Tickets. A Ticket cancelled through P10 (409 TICKET_NOT_VALID) and an unknown code
// (404 TICKET_NOT_FOUND) are both rejected at C01 with a specific message and no confirmation button.
try {
	StaffUi.loginAsStaff()
	StaffUi.openCheckInForTrip(GlobalVariable.s03TripId as String)
	StaffUi.checkTicket(GlobalVariable.s03CancelledTicket as String)
	StaffUi.verifyFeedback('alert', 'Vé đã bị hủy', 'không thể check-in')
	StaffUi.verifyNoConfirmButton()
	StaffUi.checkTicket('TK-KHONGTONTAI0000')
	StaffUi.verifyFeedback('alert', 'Không tìm thấy vé', 'Kiểm tra lại mã')
	StaffUi.verifyNoConfirmButton()
} finally {
	StaffUi.close()
}
