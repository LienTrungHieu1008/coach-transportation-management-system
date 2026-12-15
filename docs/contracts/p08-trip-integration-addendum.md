# P08 Trip Operations integration addendum

This isolated branch integrates Trip Operations commits `c207957` and `b96c071`
with Booking P08. Phuong and Hieu should review the additive Trip contract change
before either source PR is merged. No migration, dependency, or HTTP contract changes.

`TripOperationsPort.readNewSalePreview(...)` is a read-only, lock-free method that
joins the caller's REPEATABLE READ transaction. Both Spring metadata and actual
PostgreSQL isolation/read-only settings are checked before facts are read. It returns the same Trip-owned
time, fare, status, Vehicle assignment, and selected-seat facts as the locked sale
verification. It cannot be used to authorize a write. The existing P07
`TripQueryPort.getSeatAvailabilityFacts(...)` supplies the complete layout in the
same preview snapshot. Confirm discovers the Vehicle, locks Vehicle then Trip,
gets a fresh server time, verifies the sale, and reads the complete P07 layout
while holding both locks. The Booking adapter rejects disagreements between the
two Trip-owned results, including selected labels and layout identity.

The selected-seat result from `NewSaleTripFacts` alone cannot reconstruct all
physical seats or their positions. Booking continues to use the complete layout
for allocation consistency and uses the selected labels for snapshots. Booking
does not query Trip tables. `STALE_DISCOVERY` maps to `BOOKING_UNAVAILABLE` in
this branch; an outer whole-transaction retry policy remains an owner decision.

Trip Operations now distinguishes `STOP_NOT_SERVED` and
`ESSENTIAL_DATA_INCOMPLETE` from `INVALID_SEGMENT` and infrastructure
`TRIP_DATA_UNAVAILABLE`. Booking maps them to its existing 422, 409, 422, and
503 responses respectively. Invalid transaction and lock-order violations are
implementation faults mapped to existing 500 `INTERNAL_ERROR`. These two added
Trip error values require Phuong and Hieu's contract review; no public code was
added.
Spring `MANDATORY` propagation failures are also treated as internal contract
violations; database transaction failures remain unavailable responses.

Production acceptance still requires an Identity-owned contact adapter and
cross-module review. The PostgreSQL integration test uses a contact test double.
