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
