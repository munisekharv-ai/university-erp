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
