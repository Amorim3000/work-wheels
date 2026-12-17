# EXP-I5-MAINT-02 — Charter (follow-up to EXP-I5-MAINT-01)

- **Mission:** explore the maintenance screens where automated tests are thin: stale screens open in two tabs, reassignment between two technicians, phone width in every area, and keyboard-only use. The aim is to find wrong or silent outcomes.
- **Target:** `main` `207b4f1`, on an isolated stack (`make up ENV=e2e BASE_PROJECT=ww-exp5`) with synthetic data. A second technician is created through the real invitation flow (`provisionAccount`).
- **Risks:**
  - S1: a stale tab overwrites or hides a newer change;
  - S2: reassignment leaves the ticket visible to the wrong technician;
  - S3: a page wider than a 360 px phone;
  - S4: focusable controls with no accessible name or no visible focus.
- **Out of scope:** load, security testing, and billing or bookings (not on main).
- **Budget:** 45 minutes. D18 applies: a person reproduces each candidate defect before it goes to Jira.
- **Origin:** the "Not covered" list of EXP-I5-MAINT-01. Nuno Costa asked on 2026-12-17 for everything possible to be done ("Avança com tudo o que conseguires fazer"); he still has to approve this charter by signing below.

Approved: ______ (Nuno Costa, date)
