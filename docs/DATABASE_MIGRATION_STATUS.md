# Database migration status

Flyway V1–V9 are preserved. V10 adds RLS-protected compatibility snapshots for assignments, submissions, categories, notifications and quizzes. The opt-in Java SQL account mode uses the existing users table for role lists and roster lookups and updates activation atomically. Read views omit password hashes. Existing bcrypt credentials and IDs are unchanged.

Import the original four learning files using the documented read-only dry run. To also reconcile the five V10 datasets, add --include-supporting and provide explicit snapshots for each. Pass --apply only on the authorized isolated restore. Validate account IDs, roles and emails first. Confirm assignment and student ownership, reconcile counts, review conflicts and retain the original backups. Keep both new production flags off until authorized reconciliation succeeds.

Remaining Java writes to legacy files include practice exam result details, admissions, feedback, and all fallback paths while migration flags are disabled. Monitoring history import, older images and arbitrary document uploads still need a verified migration. Billing remains SQL-backed where implemented. Express remains an independent file-backed rollback service and should not share writes with Java during cutover.

V11 adds an RLS-enabled compatibility snapshot for practice results. Enable LEARNSPACE_POSTGRES_PRACTICE_RESULTS only after reviewing Flyway V11 and reconciling the intended environment. Add --include-practice and a populated exam_results.json file to include legacy detail rows. The importer validates the result ID, student identity and answers array. It imports detail snapshots. Reconcile existing SQL exam submission summaries separately.

The local clone accepted one populated snapshot record for each of the ten datasets on dry-run, apply and repeat apply. Admissions, feedback, historical monitoring files and arbitrary uploads remain outstanding. Official exam workflows and assignment submission parity still require separate implementation or verification.
