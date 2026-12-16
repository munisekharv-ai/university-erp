# Week 10: onboarding and support (16 Dec 2026)

## W06 Onboarding: Demo University (synthetic) into staging
- Spec: `ops/onboarding/demo-university.json`. Loader: `scripts/onboard-university.sh` (safe to re-run).
- Result: 1 campus, 1 school, 2 departments, 2 programs, 3 courses, academic year 2026-27, 4 staff (COE, 2 evaluators, HOD) and 12 students. **22 created, 0 errors**; a second run reported **22 already present, 0 created**.
- Smoke check as the Demo University COE: created exam DU-CS201-ES with 4 question parts; the COE sees the 12 students and 2 evaluators.
- K03 knowledge for this institution already exists (`ops/knowledge/k03/demo-university/`).

## W07 Support: TKT-0001
| Step | Record |
|---|---|
| Raised | TKT-0001 (HIGH, demo-university): "New users can keep the shared onboarding password". Found during onboarding: all 16 accounts shared `Welcome@2026` and nothing made users change it |
| Routed | Work order WO-0003 on `wo/WO-0003-force-password-change-after-onboarding-o` |
| Fix | Admin-created and reset accounts must change their password before any other API call; the app shows a "Choose your own password" screen; reusing the same password is refused |
| Verified in staging | 11/11 ticket checks (blocked until changed, clear message, fresh token, old password dead, reset re-applies, admin unaffected); acceptance 32/32; restart drill 10/10; browser check of the new screen |
| Remediation | The 16 Demo University accounts created before the fix were given an admin reset in staging, so they now must change their password too |
| Closed | After CI passed on WO-0003 |

Human decisions needed: none during the cycle. Landing WO-0003 on `main` needs Ramesh.
