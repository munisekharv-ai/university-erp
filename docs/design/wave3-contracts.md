# Phase 2 wave 3 contracts (weeks 17–18)

Wave 3 covers M12, M13, M14, M15 and M20. The schedule's wave 3 demonstration is: receive an asset, raise a service request, and issue a transport pass linked to a fee record. This file grows as each module lands.

## M12 Procurement, Inventory and Assets (WO-0012, migration V8, package `procurement`)

Owner agent: M12. New role: `STORES` (Stores and Purchase Officer).

### Flow

1. **Purchase request.** Faculty, HODs, deans, registrars and stores raise a request for their own department (taken from their account). An item can appear once per request. Number `PR-nnnnnn`.
2. **Approval.** Only the HOD of that department, or an admin, approves or rejects (a rejection needs a reason). The requester can never decide their own request; the table enforces this too. A decided request is final.
3. **Purchase order.** Stores places one order per approved request, with a vendor. Items must be on the request, and quantities cannot exceed what was approved. The request becomes `ORDERED`. Number `PO-nnnnnn`.
4. **Goods receipt.** Stores receives goods against the order, up to the outstanding quantity per line. The order moves `ISSUED` → `PARTLY_RECEIVED` → `RECEIVED`. Number `GRN-nnnnnn`.
   - **Consumables** enter stock as a `RECEIPT` movement.
   - **Assets** get one tag per unit (`AST-nnnnnn`) in the asset register, owned by the requesting department, at the order's unit price.
5. **Stock issue.** Stores issues consumables to a department. Stock movements are append-only, and the balance can never fall below zero (checked by the service and by a database trigger).
6. **Asset register.** Stores transfers an asset to a department, custodian and location; sends it for repair and back; and disposes of it (not before it was received). A disposed asset is final. Every change is an append-only asset event. A custodian sees the assets they hold.

### Endpoints (`/api/procurement`)

| Method and path | Who |
|---|---|
| `GET/POST /vendors` | read: ADMIN, STORES, HOD, DEAN, FINANCE, AUDITOR; write: ADMIN, STORES |
| `GET/POST /items` | read: requesters, FINANCE, AUDITOR; write: ADMIN, STORES. Items show `inStock` (consumables) or `assetsInService` (assets) |
| `GET /items/{id}/movements`, `POST /items/{id}/issue` | read roles; issue: ADMIN, STORES |
| `GET/POST /requests`, `GET /requests/{id}` | requesters (ADMIN, STORES, HOD, DEAN, FACULTY, REGISTRAR). Faculty see their own; an HOD sees their department's; ADMIN, STORES, DEAN, FINANCE and AUDITOR see all |
| `POST /requests/{id}/approve`, `/reject` | ADMIN, or the HOD of the request's department |
| `GET/POST /orders`, `GET /orders/{id}`, `POST /orders/{id}/receipts` | read roles; write: ADMIN, STORES |
| `GET /assets?departmentId=&status=`, `GET /assets/{id}` (with history) | read roles |
| `GET /assets/mine` | any signed-in user (assets they hold) |
| `POST /assets/{id}/transfer`, `/repair`, `/return`, `/dispose` | ADMIN, STORES |

### Checks

`scripts/wave3-procurement.sh`: 52 checks covering vendors and items, request approval rules, order limits, partial and full receipt, asset tagging, stock that cannot go negative, custody, repair and disposal. It runs as its own CI step.

## M13 Library Management (WO-0013, migration V9, package `library`)

Owner agent: M13. New role: `LIBRARIAN`.

### Rules

- **Catalogue.** A title has a unique ISBN; each copy has a unique accession number and a shelf. Anyone signed in can search the catalogue.
- **Loan policy by borrower type** (table `library_policy`): students 4 books for 14 days at 2.00 a late day; faculty 10 books for 30 days, no fine; staff 4 books for 21 days at 1.00 a late day.
- **Issue** (librarian only) is refused when the copy is not free, the borrower is at their limit, has unpaid fines, has an inactive account, or has left the university (M11 employee record `EXITED`).
- **Renewal**, by the borrower or the librarian: once per loan, on or before the due date, and only if nobody is waiting for the title. The new due date counts from the renewal day.
- **Holds.** A borrower can queue only when no copy is on the shelf, and not for a title they already have. When a copy comes back (or is added), it is kept (`ON_HOLD`) for the first person waiting and can be issued only to them. Cancelling a ready hold passes the copy to the next person.
- **Fines.** A late return raises a fine (days late times the daily rate). A lost copy closes the loan with a replacement-cost fine. The librarian records payment with an `LIB-nnnnnn` receipt; fines and payments are append-only.

### Endpoints (`/api/library`)

| Method and path | Who |
|---|---|
| `GET /titles?q=`, `GET /titles/{id}`, `GET /policy` | anyone signed in |
| `POST /titles`, `POST /titles/{id}/copies`, `POST /copies/{id}/withdraw` | ADMIN, LIBRARIAN |
| `POST /loans`, `POST /loans/{id}/return`, `POST /loans/{id}/lost` | ADMIN, LIBRARIAN |
| `POST /loans/{id}/renew` | the borrower, ADMIN, LIBRARIAN |
| `GET /loans?userId=&open=`, `GET /fines?userId=&unpaid=` | ADMIN, LIBRARIAN, AUDITOR |
| `GET /loans/me` | anyone: own loans, holds, fines and unpaid total |
| `POST /holds`, `POST /holds/{id}/cancel` | the borrower (cancel also ADMIN, LIBRARIAN) |
| `POST /fines/{id}/pay` | ADMIN, LIBRARIAN |

### Checks

`scripts/wave3-library.sh`: 43 checks, its own CI step.

## M14 Campus Services (WO-0014, migration V10, package `campus`)

Owner agent: M14. New role: `CAMPUS` (Campus Services Officer; technicians hold the same role).

### Service requests

- **Raise.** Anyone signed in, students included, raises a request with a category (electrical, plumbing, carpentry, housekeeping, IT, hostel, other), a priority and a location. It can name an asset tag from the M12 register, but not a disposed asset. Number `SR-nnnnnn`.
- **Due time** comes from the SLA table `service_sla`: HIGH 24 hours, MEDIUM 72, LOW 168. Open or assigned requests past their due time are listed with `?overdue=true`.
- **Assign.** Campus services assigns the request to an active member of campus staff (role `CAMPUS`). It can be reassigned while it is open.
- **Resolve.** Only the assignee resolves it, with a note.
- **Confirm or reopen.** Only the person who raised it confirms (`CLOSED`) or reopens it with a reason. A reopened request goes back to the same assignee with a fresh due time, and the reopen count goes up.
- **Cancel.** The raiser, or campus services, can cancel until it is resolved.
- People see only the requests they raised; campus services and auditors see all. Every step is an append-only event in `service_request_event`.

### Facility bookings

- Campus services registers facilities (auditorium, seminar hall, sports, guest house) with a capacity.
- Staff (not students) request a booking. It is refused if it overlaps a requested or approved booking of the same facility (back-to-back is fine), or if attendees exceed capacity. The service checks this and a database trigger backs it up.
- Campus services approves or rejects (with a reason); the booker or campus services can cancel, which frees the slot.

### Endpoints (`/api/campus`)

| Method and path | Who |
|---|---|
| `POST /requests`, `GET /requests/mine`, `GET /requests/{id}` | anyone signed in (own requests) |
| `GET /requests?status=&overdue=` | ADMIN, CAMPUS, AUDITOR |
| `GET /requests/assigned`, `POST /requests/{id}/assign`, `/resolve` | ADMIN, CAMPUS (resolve: the assignee only) |
| `POST /requests/{id}/confirm`, `/reopen` | the raiser |
| `POST /requests/{id}/cancel` | the raiser, ADMIN, CAMPUS |
| `GET /facilities`, `GET /facilities/{id}/bookings?from=&to=` | anyone signed in |
| `POST /facilities`, `GET /bookings`, `POST /bookings/{id}/approve`, `/reject` | ADMIN, CAMPUS (list also AUDITOR) |
| `POST /bookings` | staff roles (not students) |
| `POST /bookings/{id}/cancel` | the booker, ADMIN, CAMPUS |

### Checks

`scripts/wave3-campus.sh`: 40 checks, its own CI step. The setup receives two projectors through M12 and disposes of one, so the asset link is tested end to end. This covers the wave 3 "service request" demonstration.

## M15 Student Support and Grievances (WO-0015, migration V11, package `support`)

Owner agent: M15. New roles: `GRIEVANCE` (Grievance Redressal Cell) and `COUNSELLOR`.

### Grievances

- **Raise.** Only enrolled students raise grievances. Number `GRV-nnnnnn`. The handling office has 15 days (`dueOn`).
- **Routing** (table `grievance_route`): academic → HOD of the student's department; examination → COE; fees → finance; hostel → campus services; harassment → grievance cell (confidential); other → grievance cell.
- **Confidentiality.** Harassment complaints are visible only to the student and the grievance cell, not to admins or auditors. Other grievances are visible to the student, the handling office (an HOD sees only their department), and read-only to admins and auditors.
- **Fee link (M10).** A fee grievance can cite an invoice, but only the student's own.
- **Flow.** The handler takes the case (`IN_REVIEW`) and resolves it with a note. The student accepts (`CLOSED`) or appeals once (`ESCALATED`, with a fresh 15 days). A cell member who did not handle the case gives the final decision (`DECIDED`). The student can withdraw before it is resolved. Every step is an append-only event.

### Counselling

- Counsellors publish slots (15–120 minutes, in person or online); a counsellor's slots cannot overlap and must be in the future.
- A student books a free future slot, at most one live appointment per day. The student or the counsellor can cancel, which reopens the slot.
- The counsellor closes the session as completed or no-show, with an optional note. Notes live in their own table and are readable only by the counsellor who wrote them; appointment lists show only whether a note exists.

### Endpoints (`/api/support`)

| Method and path | Who |
|---|---|
| `POST /grievances`, `GET /grievances/mine`, `POST /grievances/{id}/accept`, `/appeal`, `/withdraw` | the student |
| `GET /grievances?status=&overdue=` | handling offices, the cell, ADMIN and AUDITOR (each sees only what is listed above) |
| `GET /grievances/{id}` | the student, the handling office, the cell; ADMIN and AUDITOR unless confidential |
| `POST /grievances/{id}/take`, `/resolve` | the handling office or the cell |
| `POST /grievances/{id}/decide` | GRIEVANCE (not the member who handled it) |
| `POST /counselling/slots` | COUNSELLOR |
| `GET /counselling/slots`, `GET /counselling/appointments/mine` | anyone signed in |
| `POST /counselling/appointments` | STUDENT |
| `POST /counselling/appointments/{id}/cancel` | the student or the counsellor |
| `POST /counselling/appointments/{id}/complete`, `GET .../note` | the counsellor of that appointment |

### Checks

`scripts/wave3-support.sh`: 50 checks, its own CI step.

## M20 Transport Management (WO-0016, migration V12, package `transport`)

Owner agent: M20. New role: `TRANSPORT` (Transport Officer).

### Rules

- **Routes** have a fee per semester, ordered stops whose pickup times get later along the route, and one vehicle. A vehicle runs only one active route, and its seats cap how many passes the route carries in a semester.
- **Apply.** An enrolled, active student applies for a route, a stop on that route, and a semester. A student holds at most one live pass or application per semester. Number `TP-nnnnnn`.
- **Approve.** Transport approves only when the route has a vehicle and a free seat. Approval asks M10 to issue a separate `TRANSPORT` fee invoice for the route fee (line `TRANSPORT_<route>`), and the pass is linked to that invoice.
- **Active only when paid.** The pass shows `AWAITING_PAYMENT` until the linked invoice is `PAID` in M10 (payments and concessions are recorded there as usual), then `ACTIVE`. The on-board check (`GET /passes/check/{passNo}`) reports valid only for an active pass.
- **Reject or cancel.** Transport rejects an application with a reason. The student or transport cancels a pass, which frees the seat; the invoice stays in M10, and any refund is a finance decision.

### Change to M10

`fee_invoice` now has a `purpose` (`TUITION` or `TRANSPORT`); a student can hold one invoice per purpose for a semester. Tuition generation counts only tuition invoices, so it behaves exactly as before. `FinanceService.issueSingle` lets other modules raise a one-line invoice in the same numbering series. Invoice responses include `purpose`.

### Endpoints (`/api/transport`)

| Method and path | Who |
|---|---|
| `GET/POST /vehicles`, `POST /routes`, `POST /routes/{id}/stops`, `POST /routes/{id}/vehicle` | ADMIN, TRANSPORT |
| `GET /routes`, `GET /routes/{id}` | anyone signed in |
| `POST /passes`, `GET /passes/mine` | STUDENT |
| `GET /passes?routeId=&status=` | ADMIN, TRANSPORT, FINANCE, AUDITOR |
| `GET /passes/{id}` | the student, or those staff roles |
| `POST /passes/{id}/approve`, `/reject`, `GET /passes/check/{passNo}` | ADMIN, TRANSPORT |
| `POST /passes/{id}/cancel` | the student or ADMIN, TRANSPORT |

### Checks

`scripts/wave3-transport.sh`: 35 checks, its own CI step. It includes the wave 3 demonstration: a pass is approved, its transport invoice appears in M10 beside the tuition invoice, a part payment leaves the pass waiting, and paying the balance makes it valid on board.

## Wave 3 demonstration (weeks 17–18): complete

| Demonstration | Where it is shown |
|---|---|
| An asset receipt | M12: goods received against a purchase order create tagged assets in the register (`wave3-procurement.sh`) |
| A service request | M14: a request naming an M12 asset is assigned, resolved, reopened and closed (`wave3-campus.sh`) |
| A transport pass linked to the appropriate fee record | M20: the pass is valid only once its M10 transport invoice is paid (`wave3-transport.sh`) |

## Wave 3 screens (WO-0017)

Five new screens, each in the side menu for the roles that use it. Screenshots are in `docs/screenshots/wave3/`, taken against a test database seeded by the five wave 3 check scripts.

| Screen | Staff view | Student and staff self-service |
|---|---|---|
| Procurement and assets (M12) | Purchase requests with HOD approve or reject; place an order from an approved request; receive goods (new asset tags are listed); items and stock with issue; asset register with history, transfer, repair and disposal | Raise a purchase request (faculty, HOD); "Assets I hold" |
| Library (M13) | Issue and return desk with borrower lookup, overdue flags, return and lost; catalogue with new titles and copies; unpaid fines with payment | "My library": loans with renew, place in the hold queue, fines |
| Campus services (M14) | All requests with status and overdue filters, assign or reassign; "Assigned to me" with resolve; facility bookings with approve, reject and cancel | Raise a service request; confirm a fix or reopen it; book a facility (staff) and see a day's bookings |
| Student support (M15) | Grievance queue (each office sees only its own; admins and auditors see no confidential cases); take, resolve, and decide appeals (grievance cell); counsellors offer slots, close sessions and keep private notes | Raise a grievance (a fee grievance can pick one of the student's invoices); accept, appeal or withdraw; book and cancel counselling |
| Transport (M20) | Passes with approve and reject; routes, stops and vehicle assignment; check a pass by number | Apply for a pass; see whether it is waiting for payment or active, and which invoice to pay |

Two small endpoints were added for the screens: `GET /api/library/borrowers?q=` (librarian lookup) and `GET /api/campus/staff` (campus staff with their open request counts). Library fines now include the borrower's name.
