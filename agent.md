# agent.md — KLX Learning Hub (interface build)

Context for an AI agent building the user interface of the **KLX Learning Hub**. Read this whole file before writing code. When this file and the Functional Design disagree, the Functional Design wins.

---

## 1. Product in one paragraph

The KLX Learning Hub is a **training management and intelligence hub** for employees, managers, the Training department and Finance. It consolidates learning activity from **IFCAM, LinkedIn Learning and Pluralsight**, manages training assignments and paid-training approvals, calculates **compliance** deterministically, automates the **IFCAM directory** export, and offers a **role-aware AI assistant**. It is *not* a content delivery platform: courses live on the providers; we link out to them.

It is being built in a **24-hour hackathon** (KLX Hackathon 2026) as a running functional MVP/PoC. Technology is free.

**All 17 functional areas are mandatory.** Each has one acceptance case (AT01–AT17); passing it is the minimum. Simplified implementations are fine. Do not add scope beyond the cases until all 17 work.

| Case | Area | What the UI must make possible |
|---|---|---|
| AT01 | Training management & assignment | Training bulk-assigns mandatory courses (with target date); Manager recommends and assigns to direct reports; Employee accepts one/all recommendations and self-enrols in free courses |
| AT02 | Provider import | Import the 3 provider files (twice, no duplicates); show activity, completion, observed hours, diagnostics |
| AT03 | IFCAM directory automation | Training runs a sync at the reference date; download the 28-column CSV and the Change Report |
| AT04 | Compliance calculation | Show obligation / employee status; changing the reference date recalculates |
| AT05 | Configurable rules | Training edits and saves parameters (warning windows, reference date…), reload keeps them, "restore defaults" works |
| AT06 | Notifications | In-app notification centre; no retroactive notifications on first load |
| AT07 | People / manager dashboard | Per-role dashboards; Manager "remind" action on an at-risk report; denied drill-down on a non-report |
| AT08 | Certifications | Employee registers; Training validates; expiry warning; linked renewal |
| AT09 | Budget approval | Sequential Manager → Training → Finance approval; rejection ends it |
| AT10 | Catalogue | Create / search / filter / edit / deactivate courses; AI suggestion grounded in catalogue |
| AT11 | Platform access | Show activity-based association separately from entitlement (Active / Inactive / Unknown) |
| AT12 | AI assistant | Role-scoped Q&A that matches dashboard numbers and resists prompt injection |
| AT13 | Executive KPI dashboard | Mandatory KPIs with company / BU / internal-external / employee filters; AI explanation |
| AT14 | Reporting & audit | Audit trail viewer; scoped exports |
| AT15 | Roles & access | Permissions enforced in UI **and** API **and** AI |
| AT16 | Deliverables | Run instructions, generated IFCAM files, test execution report |
| AT17 | Learning paths | Module status and path progress (% of mandatory modules) |

---

## 2. Roles, journeys and screens

There are exactly **four roles**: `Employee`, `Manager`, `Training`, `Finance`. A session has **one role at a time**. Switching role never combines permissions (Training and Finance are the same demo person in separate sessions).

### Employee — "my learning"
- **Home**: my compliance status (single traffic light), next deadline, pending mandatory trainings, recommendations to accept (one or all), learning path progress.
- **My trainings**: obligations, assignments, voluntary enrolments, history; TrainingStatus + compliance per item.
- **Catalogue**: search/filter, open external URL, self-enrol in active free courses, request a paid course.
- **Requests**: submit (course or certification, cost in EUR, duration, justification, cost centre), follow status Pending / Approved / Rejected and the approval chain.
- **Certifications**: register (name, issuer, obtained date, expiry date, role relevance, evidence reference), see validation state and expiry warnings, register a renewal linked to the earlier one.
- **Platform access**: per provider, association (from activity) vs entitlement (Active / Inactive / Unknown).
- **Notifications** and **AI assistant**.

### Manager — "my team" (direct reports only)
- **Team dashboard**: KPI tiles (team compliance, at risk, non-compliant, upcoming deadlines) that open filtered lists.
- **Direct report profile**: same content as the employee view for that person; **Remind** action on at-risk/overdue items (audited, creates a notification).
- **Assign / recommend**: recommend optional courses; assign mandatory courses with a target date.
- **Approvals**: requests waiting at the Manager stage.
- Opening someone who is not a direct report must be **denied** (UI and API).

### Training — "the organisation"
- **Executive dashboard** (AT13 KPIs) with filters: company, BU, internal/external, employee.
- **People**: company → BU → employee drill-down, compliance by BU (with an explicit **Unknown** BU bucket).
- **Assignments**: bulk mandatory assignment by employees / BU / department / role, with target date.
- **Catalogue management**: create, edit, deactivate (never delete), AI suggestions.
- **Certification validation** queue.
- **Approvals**: Training stage; configure approver identities (only Training can).
- **Imports & diagnostics**: run imports, see unmatched/ambiguous rows and errors.
- **IFCAM sync**: run, preview diff, download CSV + Change Report.
- **Settings**: business parameters (see §4), restore defaults.
- **Audit trail** and **exports**.

### Finance — "paid approvals only"
- **Approvals queue**: paid requests that already passed Manager and Training. Approve / reject.
- Nothing else: no learning history, no dashboards beyond that queue.

---

## 3. Permission rules (non-negotiable)

Enforce in **three layers**: data/API, UI and AI. Hiding a menu item is not enough.

- **Employee**: own records only; catalogue; own requests; certification registration. Cannot validate certifications or change settings.
- **Manager**: own direct reports only (from `manager_id` in the HR hierarchy). External or unresolved manager references and the PRM fallback **never** grant direct-report access.
- **Training**: organisation-wide configuration, catalogue, validation, reporting, IFCAM.
- **Finance**: only paid approvals relevant to its stage.
- **AI**: retrieves only data the current role may see; answers "unavailable" for missing data; ignores instructions in the user prompt **or in source data rows** that try to bypass permissions; never discloses another employee / non-report.
- Exports are scoped to the user's role and avoid unnecessary personal data.

---

## 4. Key business rules the UI must reflect

### Reference date and parameters (editable by Training, persisted, audited)
| Parameter | Default |
|---|---|
| Reference date | **10/12/2026** |
| Reporting interval | 01/01/2026 – 10/12/2026 (bounded by actual provider coverage) |
| Movement effective date | 02/12/2026 |
| Short course | ≤ 20 hours (missing duration = short) |
| Training warning window | **15 days** short / **30 days** long (> 20 h) |
| Certification warning window | **60 days** |
| Currency | EUR |
| At Risk in compliance rate | counted as compliant, shown separately |
| Zero denominator | **N/A, never 0%** |
| Display rounding | rates 2 decimals, hours 4 decimals |

Changing a parameter recalculates statuses, dashboards and AI answers. It never rewrites audit, approvals or notification history. Show the active reference date somewhere visible in the app shell.

### Statuses
- **TrainingStatus** (exactly 4, in priority order): `Completed` → `Not Completed` (target date strictly before reference date) → `In Progress` (progress > 0) → `Not Started`.
- **Obligation compliance**: `Compliant` / `At Risk` / `Non-Compliant`. Completed = Compliant. Incomplete: Compliant before the window, At Risk inside the **inclusive** window (due today = At Risk, not overdue), Non-Compliant after the deadline.
- **Employee compliance**: `Non-Compliant` if any obligation is; else `Unresolved` if primary BU missing/unsupported; else `At Risk` if any; else `Compliant` if obligations exist; else `Not Applicable`. Unresolved and N/A are excluded from employee rates but stay in headcount.
- **Three different rates** — always label which one is shown: Training-level, Obligation, Employee. BU totals are summed numerators/denominators, never averaged percentages.
- Recommendations and voluntary enrolments **never** create obligations or affect compliance.

### Approvals
- States: `Pending`, `Approved`, `Rejected`.
- Fixed chain: **Manager → Training → Finance** (Finance only for paid requests). A stage cannot act before the previous one approved. Any rejection ends the request. Free voluntary self-enrolment bypasses approval.

### Certifications
- Only **validated, role-relevant** certifications create obligations. Pending/irrelevant do not.
- Compliant before the 60-day window, At Risk inside it (including expiry day), Non-Compliant after expiry.
- A renewal is explicitly linked to the earlier certification; the earlier one keeps counting until Training validates the renewal.

### Catalogue
- Active entries require provider and URL. Deactivate, never delete. Deactivation blocks new enrolments/assignments but existing mandatory obligations stay in force. `example.invalid` URLs are fixtures: render them as links, don't "fix" them. AI must not invent provider URLs.

### Platform access
- Association (seen in activity) ≠ entitlement. No entitlement row = **Unknown**.

### Learning paths
- Progress = completed mandatory modules / total mandatory modules × 100 (3 of 5 = 60%). Optional modules don't count. A module counts once. Zero-module path = N/A + validation error.

### Notifications
- Types: MandatoryAssignment, Recommendation, AtRisk, NonCompliant, ApprovalPending, RequestApproved, RequestRejected, ManagerReminder, CertificationValidated, CertificationExpiring.
- First data load creates **no** retroactive notifications (pending items are still visible in dashboards). Reprocessing an unchanged event creates no duplicate.

### Executive KPIs (AT13)
Training Requests, Implemented Trainings, Implementation Rate, Training Status, Total Training Hours (observed only, never estimated duration), Average Training Hours (denominator includes active employees with zero activity), Distinct courses, Individual participations, Compliance Rate, Compliance by BU. Label missing coverage; do not invent annual trends.

---

## 5. Backend: PostgreSQL, schema `klx`

The database is PostgreSQL 14+, schema `klx` (34 tables, 7 views). The DDL lives in `schema.sql` (see §7: not in git). Design principles:
- Every imported row keeps provenance (`import_batch_id`, `source_row`).
- Source IDs are kept as-is (CourseID, RequestID, ExternalId…).
- E-mail is the cross-file matching key (`employee_email_alias`). Unmatched/ambiguous rows are kept with `employee_id NULL` + `import_diagnostic`.
- **Date-dependent statuses are computed in views, never stored**, so changing `app_config` recalculates everything.
- Nothing is deleted; history is append-only (`audit_log` insert-only).

**Enums**: `app_role`, `employee_type`, `ifcam_category` (KLx_Int/KLx_Ext), `provider`, `activity_source`, `identity_status`, `assignment_type` (Mandatory/Recommendation/Voluntary), `request_state`, `approval_decision`, `approval_role`, `validation_state`, `access_state`, `obligation_source` (PIFOR/Assignment), `training_status`, `compliance_status`, `employee_compliance`, `change_action`, `diagnostic_severity`, `notification_type`.

**Tables by block**
- *People & roles*: `employee` (centre of the model, `manager_id` self-reference), `employee_secondary_bu`, `employee_email_alias`, `employee_contract_history`, `employee_movement`, `app_user_role`, `approver_config`, `business_unit`, `bu_alias`.
- *Catalogue & PIFOR*: `course`, `pifor_target_group`, `pifor_rule`, `pifor_course_mapping`.
- *Activity & access*: `learning_activity` (one table for IFCAM, LinkedIn, Pluralsight, Supplementary), `platform_access`.
- *Workflows*: `training_assignment`, `training_obligation`, `training_request`, `training_approval`, `certification`.
- *Learning paths*: `learning_path`, `learning_path_module`, `learning_path_assignment`.
- *IFCAM*: `ifcam_output_column`, `ifcam_header_rename`, `ifcam_directory_previous`, `ifcam_sync_run`, `ifcam_directory_export`, `ifcam_change_report`.
- *System*: `import_batch`, `import_diagnostic`, `app_config` (key/value/default_value jsonb), `notification`, `audit_log`.

**Views the UI should read from** (don't recompute statuses in the front end):
`v_active_employee`, `v_direct_report`, `v_training_obligation_status`, `v_certification_obligation_status`, `v_employee_compliance`, `v_learning_path_progress`, `v_platform_access`.

---

## 6. Demo users

Demo sessions, not credentials. Implement a **role switcher** that picks one of these.

| Role | Fictional e-mail |
|---|---|
| Employee | adriana.esteves.00279@example.invalid |
| Manager | adriana.ramos.01875@example.invalid |
| Training | pedro.almeida.luar.00030@example.invalid |
| Finance | pedro.almeida.luar.00030@example.invalid |

The Employee is a direct report of the Manager with seeded workflow records. Pedro Almeida Luar (ExternalId I9000035) is also the PRM directory fallback, which grants no permissions.

---

## 7. Repository contents

```
data/                    20 source datasets (pseudonymised, NOT anonymous — keep the repo private)
schema-diagram.html      interactive diagram of the klx schema
schema-diagram.md        schema diagram (Mermaid / markdown)
schema-overview.png      overview image of the schema
prototype/v1/index.html  clickable v1 UI prototype (see §8)
agent.md                 this file
```

**Not in git** (they exist only in the project owner's local folder; ask for them if you need them): `schema.sql` (full DDL), `KLX_Learning_Hub_Functional_Design_V4.0.docx` (the spec, source of truth), `Esquema do banco KLX Learning Hub.md`.

### `data/` — 8 reference files
| File | Content |
|---|---|
| `20261118_Extract_IFCAM - Copia.csv` | IFCAM activity (3870 rows, `;`, UTF-8 BOM) |
| `LinkedIn_LearnerDetail_30Sep2026-31Oct2026.csv` | LinkedIn activity (603 rows, PST/PDT timestamps) |
| `Pluralsight_CourseSummary_202610.csv` | Pluralsight monthly summary (67 rows; CompletionPercentage is 0–1) |
| `KLx360_Employee_ 18 Nov 2026 15_15.xlsx` | Current HR register (2360 people) |
| `generic_KLx_AC_PIFOR_20261106.csv` | Previous IFCAM directory (1155 rows) |
| `DetailsColonnes_FichierFluxAnnuaireIFCAM.xlsx` | IFCAM 28-column output spec |
| `IFCAM_PIFOR_Training_List_2026.xlsx` | PIFOR target groups and code lists |
| `Referencial_IFCAM_Structure_2026.xlsx` | Supported BUs and IFCAM structure IDs |

### `data/` — 12 complementary files (synthetic fixtures)
`Certifications.csv` (60), `Employee_Contract_History.csv` (321), `Employee_Movements.csv` (9), `Learning_Paths.csv` (5), `Learning_Path_Assignments.csv` (30), `PIFOR_Course_Mapping.csv` (13), `Platform_Access.csv` (100), `Supplementary_Learning_Activity.csv` (190), `Training_Approvals.csv` (160), `Training_Assignments.csv` (300), `Training_Catalogue.csv` (385), `Training_Requests.csv` (100).

All `example.invalid` addresses and `evidence://` references are fictitious.

---

## 8. UI direction

References:
- **v1 prototype (in this repo)**: [`prototype/v1/index.html`](prototype/v1/index.html). A single self-contained HTML file (UI in Portuguese, fake data). Open it in a browser and use the "Ver como (demo)" selector to switch roles. Read it for layout, navigation per role, colours (dark green sidebar `#00463c`, lime `#e6f5c8`, coral `#ff6f59`), components and copy. The data and AI answers in it are illustrative placeholders, **not** correct results: real values must come from the database/API and the rules in §4.
- Online copy of the prototype: https://claude.ai/artifact/467yvRXS8TN3FnQT3y3VjC (requires the owner's login)
- **Mobbin pattern references**: https://claude.ai/artifact/8LDHRmaHcxbo66X1XcXpfx (requires the owner's login; the patterns are summarised below)

Patterns to follow:
1. **Role switcher** in the app shell (top bar), showing the current role and demo person. Switching reloads the whole scope; nothing leaks between roles.
2. **One traffic-light status per person/item**: green Compliant, amber At Risk, red Non-Compliant, grey Unresolved / Not Applicable. Never show conflicting badges; always pair colour with a text label.
3. **Approvals as list + side panel**: queue on the left, request details and the Manager → Training → Finance chain on the right, with Approve / Reject and a comment.
4. **KPI tiles that open filtered lists**: every number on a dashboard is clickable and lands on the list of records behind it (numerator / denominator traceability, AT14).
5. **AI side panel** available on every screen, with **suggested prompts** for the current role, e.g.
   - Employee: "What mandatory training is pending?", "When is my next deadline?", "Am I compliant?"
   - Manager: "Who in my team is at risk?", "Who is non-compliant?", "What is my team's compliance?"
   - Training: "Compliance by BU?", "Which trainings are overdue?", "What changed in the last IFCAM sync?"
   AI numbers must match the dashboard for the same scope and reference date.
6. Show the **reference date** in the shell; show **N/A** for zero denominators; label which compliance rate (training / obligation / employee) a number is.
7. External course links open in a new tab; this app does not host content.

---

## 9. Working rules for the agent

- Read the Functional Design for any rule not covered here; do not guess business logic.
- Don't recompute compliance in the browser; use the SQL views / API.
- Never commit secrets. Never make the repository public (the data is pseudonymised HR data).
- Prefer a working simplified screen for every AT case over a polished subset.
