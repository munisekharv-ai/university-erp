# M22 Performance Based Appraisal System (PBAS)

Requested by Ramesh on 2 Jan 2027 ("PBAS is required please build this module too"). It was part of the project's goal
but missing from the 21-module plan, so it joins as module M22 with its own agent (the registry now has 28 roles).
Work order WO-0022, migration V17, package `pbas`, suite `scripts/pbas.sh` (38 checks).

## Rules followed

UGC (Minimum Qualifications for Appointment of Teachers and other Academic Staff in Universities and Colleges and
other Measures for the Maintenance of Standards in Higher Education) Regulations, 2018, Appendix II. These are still
the regulations in force as far as the sources checked on 2 Jan 2027 show; the UGC Regulations, 2025 were released
as a draft for consultation (January 2025) and a Lok Sabha answer of 21 July 2025 still calls them a draft. If they are
notified, only `UgcScoring.java` needs to change. Point values are policy: changing them is Ramesh's decision.

Sources: [UGC regulations page](https://www.ugc.gov.in/regulations/UGC_Regulations_university),
[Table 2 score sheet as published by a central university](https://www.dhsgsu.edu.in/images/Recruitment/API-Score-Sheet-Table-2-UGC-Regulation-2018.pdf),
[Table 1 as used by Uttarakhand Open University, 2026](https://uou.ac.in/sites/default/files/2026-03/cas-table1.pdf),
[PIB release of the 2025 draft](https://pib.gov.in/PressReleasePage.aspx?PRID=2090673),
[Lok Sabha answer, 21 July 2025](https://eparlib.sansad.in/bitstream/123456789/2996546/1/AU71_I6iMF7.pdf).

### Table 1 (grading)

| Part | Good | Satisfactory | Not satisfactory |
|---|---|---|---|
| Teaching: classes taken / classes assigned | 80% and above | 70% to below 80% | below 70% |
| Involvement in activities (a) to (g) | 3 or more | 1 or 2 | none |
| Overall | good teaching and at least satisfactory activities | satisfactory teaching and at least satisfactory activities | otherwise |

Activities: (a) administrative responsibilities, (b) examination and evaluation duties, (c) student co-curricular,
extension and field activities, (d) seminars, conferences and workshops organised, (e) Ph.D. guidance, (f) sponsored
research projects, (g) a publication in a peer-reviewed or UGC-listed journal.

### Table 2 (research score)

Papers 8 points (sciences, engineering, agriculture, medical, veterinary) or 10 (languages, humanities, arts, social
sciences, library, education, physical education, commerce, management), plus 5 without an impact factor, 10 below 1,
15 for 1 to 2, 20 for 2 to 5, 25 for 5 to 10, 30 above 10. Two authors get 70% each; with more than two the first,
principal or corresponding author gets 70% and the others share 30%. Books 12 (international) or 10 (national);
editor 10 or 8; chapter 5; translation 3 per chapter or paper, 8 per book. Innovative pedagogy 5, new curriculum 2,
complete MOOC 20, complete e-content course 12. Ph.D. awarded 10 (7 each when jointly supervised), thesis submitted 5,
M.Phil. or PG dissertation 2. Projects above 10 lakh: 10 completed, 5 ongoing; up to 10 lakh: 5 completed, 2 ongoing;
joint projects 50% each; consultancy 3. Patents 10 (international) or 7 (national). Policy documents 10, 7, 4
(international, national, state). Awards 7 or 5. Invited lectures 7 (abroad), 5 (international in India), 3 (national),
2 (state or university). Policy documents and lectures together count for at most 30% of the score. The appraisal shows
whether the score draws on at least three of Table 2's six headings, which a CAS promotion needs.

## How the ERP feeds it

| Source | What PBAS takes | Status in the appraisal |
|---|---|---|
| M06 Attendance | class meetings on the faculty member's timetable slots in the period = classes taken | verified |
| M08 Examinations | answer scripts they evaluated = activity (b) | verified |
| M17 Research | approved or closed projects they lead or co-lead = activity (f) and a project item; verified journal papers = activity (g) and paper items; verified chapters and patents | verified |
| Faculty member | classes assigned, discipline, impact factor and author position for papers, patent level, other activities and Table 2 items with evidence | claimed, then accepted or rejected by the HOD |

Conference papers from M17 are not imported, because Table 2 credits them only as presentations; they can be claimed
as lectures.

## Workflow

1. The IQAC opens a cycle for a period (`PB-00000`).
2. A faculty member (or a head of department, who is also appraised) starts their appraisal; ERP records import at
   once and again on refresh and on submit. Only they can change it, while it is a draft or returned.
3. They submit. The head of their own department, never themselves and never another department's, accepts or rejects
   each self claim (a rejection needs a reason), then returns the appraisal with remarks or finalises it.
4. Finalising records teaching %, the three grades and the research score. The IQAC, deans and auditors read the cycle
   report; each faculty member sees their own. Every step is in the append-only `pbas_event` log.
