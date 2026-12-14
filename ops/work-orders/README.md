# Work orders (T02)

One JSON file per work order, created on the work order's own branch by `scripts/wo.sh`:

```bash
scripts/wo.sh new M08 "Hall ticket PDF download" "Hall ticket shows exam, seat and photo"
#  -> WO-0001, branch wo/WO-0001-hall-ticket-pdf-download, worktree ../erp-worktrees/WO-0001,
#     baseCommit pinned to origin/main at creation time
scripts/wo.sh status WO-0001 IN_PROGRESS "M08 agent started"
scripts/wo.sh list
scripts/wo.sh close WO-0001          # DONE + removes the worktree, keeps the branch
```

Rules:
- One work order = one branch = one worktree. Agents never share a worktree, so two workers can run in parallel.
- Pull requests are titled `[WO-nnnn] ...`. CI links its evidence to that id (see `.github/workflows/ci.yml`).
- Statuses: OPEN → IN_PROGRESS → IN_REVIEW → VERIFIED → DONE (or BLOCKED / CANCELLED). Every change is appended to `history` with the head commit.
- Merging to `main` follows `docs/operating-model/week01-roles-and-authority.md`; production releases always need Ramesh.
