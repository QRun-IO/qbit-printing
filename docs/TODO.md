# Follow-up

## Open — text time columns (second step of the table standard)

The 1.2.0 line added a date-time column beside every time kept as text and compares on it; the text columns are still written for the previous version (see the changelog and `docs/TABLE-STANDARD-postgresql.sql`).

- [ ] Two releases after the one that added the date-time columns: stop writing the sixteen `_at` text columns and remove `PrintingTimes.sync` and the read-side lookups; decide and announce how the payload time texts are produced from the date-time columns.
- [ ] In that release's schema step: drop the text columns, their indexes, the triggers and the three helper routines of the table-standard step.

## Current — release closeout (2026-11-04)

- [x] Adopt published QQQ 4.1.0-RC.21 and complete the existing local verification.
- [x] Pass normal primary CI, publish qbit-printing 1.0.0 and verify the release/registry bytes.
- [x] Publish protocol 1.0.0 and Windows connector 1.0.1; keep their distinct API/product versions documented.
- [x] Update active setup, operating, security and release documentation for Gitea and the released features.

No server 1.0 release task remains open. Deployment-specific database, IAM/provider policy and optional cross-QBit adapters remain the integrating application's responsibilities, described in the operating guides. The legacy optional Authentik diagnostic is documented as an RC.20-era fixture; updating it is not part of this release closeout.

## Historical checklists

Everything below records earlier development checkpoints. Unchecked historical items do not reopen completed or excluded release work.

## Echo integration candidate

- [x] Implement authorized operator catalog, native submission/process permission,
  exact actor/request lookup and reported driver-default media revisions.
- [x] Integrate the opt-in atomic retained-source facade using the same queue,
  current authority, immutable acceptance and exact device-event observation.
- [x] Close native callback authority changes and preserve the exact accepted
  printer-row identity during read-only request reconciliation.
- [x] Complete local combined verification on the merged 2.3.0 candidate: 189
  reported, 188 executed, one opt-in workload skip, zero failures/errors and
  Checkstyle violations (the earlier 183-test gate was pre-merge). Preserve exact
  source, draft protocol fixtures and frozen runtime hashes.
- [ ] Pass hosted CI on the final signed candidate head; local results do not
  replace it.
- [ ] Qualify Echo/Generation's exact core tuple and configured source authority;
  do not silently adopt experimental core or bypass external-upload admission.
- [ ] Publish the reviewed additive contract and coordinate client/runtime adoption
  before owner-operated end-to-end physical acceptance.

## Script quality gates

- [x] Pin Ruff and strict Pyright (official npm package) with locked restores; reject Python outside `.github/scripts/` and zero-file Pyright runs; negative tool probes pass locally.
- [ ] Observe the new `verify` job steps pass on hosted CI before relying on them.

## Integrated compiler, standards and fixture gates

- [x] Layer the reviewed Error Prone/NullAway compiler gate, null contracts and
  style corrections over the merged 2.3.0 source without relaxing any security check.
- [x] Integrated source compiles clean under Error Prone 2.51.0/NullAway/-Werror for
  main and test sources (R27), and the full local verify passed: 189 reported, 0
  failures, 0 errors, one intentional 10k-workload opt-in skip, zero Checkstyle
  violations (R28). This qualifies the integrated source only; the earlier
  133-test/204-jar results describe the old baseline.
- [ ] Observe the `development-clients` and `development-servers` jobs, the compiler
  guard and the script-quality gates pass on hosted CI.

## Small-label release cohort

- [x] Merge the 4 x 1 / 4 x 2 label profiles, compact PDF/ZPL layouts, explicit PDF job paper and their tests
  onto the strict standards tree, keeping the strict headers, null contracts and Error Prone fixes.
- [x] Cohort gate passed locally on the merged tree: strict main/test compile and full `-Pui-demo verify`, 193 tests,
  0 failures, 0 errors, one intentional opt-in skip, 0 Checkstyle violations.
- [x] CI and the README pin the final protocol commit `42c0d249f81395f00408ec0f92638dcbbf5deb03` (merged Gitea PR 2).
- [ ] Observe hosted Gitea CI, then publish and install; physical confirmation of the short labels stays an owner step (4 x 6 stock is loaded).

## Current local development qualification

- [x] Reuse production discovery and the shared major-2 gate in the optional
  native-auth probe; reproduce the old 2.1.0 rejection, then pass 12 native and
  nine default workload fake-HTTP compatibility checks without provider launch.
- [x] Rerun the eight-check native provider profile once against printing API 2.1.0
  after review; all eight passed with unchanged source hashes and owned cleanup.
- [x] Supply portable, owned Docker Start/Test/Stop commands with private synthetic
  credentials and explicit cleanup; leave the installed pairing untouched.
- [x] Run the 40-job smoke, 65 real S3 backend checks and 10,000 network jobs with
  30,000 durable server receipts and replay/isolation assertions.
- [x] Qualify real Authentik provider discovery and registered/unregistered redirect
  controls while reporting the released QQQ 1.8 native-grant absence honestly.
- [x] Qualify the separate experimental API 1.9/container-TLS native login,
  denied-user/wrong-Origin permissions, logout, short renewal and provider revocation.
- [x] Include the opt-in 10,000-job pooled-SQL/cold-reopen service regression and
  preserve separate released-artifact network/idle-latency evidence.
- [x] Publish developer tooling through PR #21, merged as
  `3592decba8087439aff5d1b75a9726c72f460cb9`: hosted 40-job/65-S3 checks,
  33 script tests on both Windows and Ubuntu, and the ordinary Java gate
  (133 reported, 132 executed, one opt-in skip, zero failures/Checkstyle violations).
  Keep experimental API 1.9 artifacts opt-in; this merge does not adopt them into
  the released application or upgrade the live paired runtime.

The older release checklists below are historical context. AWS/cloud-account
provisioning is outside the user's current local-Docker-only request.

- [x] Complete native device controls, per-record/selection actions, queue/history, dashboard and legacy-boundary integration tests; 110 tests pass with zero Checkstyle violations.
- [x] Complete 25 actual Windows Core client/native QQQ interoperability checks with table-based authentication, no printers and no jobs.
- [ ] Complete installed candidate acceptance after protected CI.
- [ ] Complete standard QQQ discovery/session/device-binding security checks and Windows auth integration; qualify the shared Authentik native grant without a private authentication fork.
- [x] Review and merge immutable protocol inputs (cc3c4e5), pass protected CI and merge the server and Windows implementations normally. Release tagging and installed acceptance remain separate.

- [x] Replace the test-document logo with the exact official Query dog asset; preserve aspect ratio and verify all PDF/thermal profiles with 73 passing tests, zero Checkstyle violations and reviewed previews.
- [x] Publish v0.1.4-rc.1 after all required release gates, verify checksums and all three asset attestations, and complete local native deployment acceptance.
- [x] Obtain user confirmation for all three updated Query diagnostic documents (Letter PDF, Zebra ZPL and Zebra PDF).
- [x] Correct S3 layout and multiline-prefix binding ambiguity; full isolated gate passes 72 tests with zero Checkstyle violations and independent review complete.
- [x] Reproduce the actual Windows-to-Linux false-expiration defect, then qualify the corrected runtime: zero SDK requests for refused reads/retries/cleanup and preserved objects, availability and accounting.
- [x] Pass fresh hosted gates for the S3 correction and approved scoped H2 input; verify exact CI artifacts, all 47 archive payloads and 204 runtime coordinates. Portable upstream keys, historical migration and production IAM remain separate qualification work.
- [x] Verify the H2 2.4.240 candidate at `fb99faf`: 67 Java tests, zero Checkstyle violations, hosted build/CodeQL/security pass, and all 204 selected runtime dependencies verified.
- [x] Qualify the exact CI artifact on an isolated closed-data copy: native frontend/authentication/query/denial/logout/retention checks, actual scheduled zero-removal tick, forced termination, read-only inspection before initialization, and successful cold restart; all 11 tables and retained state preserved.
- [x] Add the exact reviewed H2 version guard and license attribution/evidence; 17 Python guard tests and workflow lint pass.
- [x] Approve central H2 metadata record EX-0013 through standards PR #54, apply only its package-scoped workflow input and pass every fresh required check.
- [x] Qualify registered JVM-hook shutdown on exact `00dd2dd`: native acceptance, Quartz/HTTP shutdown, exit 0 and independent read-only cold inspection before initialization pass. Windows reboot/service-manager behavior remains separate.
- [x] Complete local paired-host acceptance after verified recovery backups and fresh required gates; preserve pairing and history. Native authentication/query/denial/logout, automatic connector reconnection and 365-day retention checks pass.

- [x] Finish audit regressions for native-process replay, strict options/inventory validation, retained duplicate risk and event field bounds; full gate passes 53 tests.
- [x] Implement admin-configurable document retention (one-year default), bounded scheduled cleanup and existing QQQ object-storage integration, retaining history/receipts and protecting active or uncertain output.
- [ ] Implement the optional Record Files adapter against its verified frozen contract: durable accepted-source/actor binding, legitimate current reporting identity and committed observation receipt. Adapter remains disabled; standalone printing does not depend on it.
- [x] Verify v0.1.4-rc.1 release run 41190650664, published JAR/POM/SHA256SUMS provenance and local native deployment acceptance.
- [x] Historical audit PR #10 checkpoint aeac1a6 passed hosted checks; current H2/native qualification and remaining license gate are recorded above.
- [x] Complete the independent baseline scan and current-source reviews of all five findings and remediations.
- [x] Add authenticated native QQQ local host sharing paired data with device routes and the existing scheduler; 65 tests/zero Checkstyle pass and independent source review found no blocker.
- [x] Complete live authenticated local-host deployment after isolated native and graceful/cold-copy acceptance; remote/S3 qualification remains separate under the user's local-first instruction.

- [x] Versioned shared contract and HTTP happy-path test.
- [x] Durable enrollment, device-scoped authentication, inventory and printer approval.
- [x] PDF/ZPL queue, idempotency, content integrity and status events.
- [x] QQQ metadata and native enrollment/enable/test-print processes.
- [x] Durable enqueue EffectTarget for QQQ workflows.
- [x] Verify local laser output from connector and installed LocalSystem service; user confirmed both pages.
- [x] Confirm physical built-in ZPL and PDF output on the connected Zebra; scanning and measured alignment remain separate checks below.
- [x] Add separate synthetic native QQQ frontend preview host.
- [x] Replace identifier text inputs with tenant-scoped, device-dependent selectors and add table/record actions.
- [x] Qualify authenticated local QQQ host integration with preserved pairing/history and native retention scheduling.
- [ ] Qualify remote QQQ host deployment and production authentication/facility policy.
- [x] Separate local printer availability from server approval and block withdrawn queues.
- [x] Prepare public repository documentation, license, CI and GitHub prerelease artifacts.
- [x] Verify remote CI/security and publish v0.1.0-rc.1 JAR/POM/checksum assets.
- [x] Client-owned device/printer name, description and location synchronized into native QQQ metadata.
- [x] Implement the dedicated QQQ object-storage document backend; live S3/IAM qualification remains pending configuration.
- [ ] Logical destination mappings.
- [x] Run the coordinated Java gate for profile migration, long text and 10,000-row bounded-history regressions; included in the passing 28-test v0.1.3-rc.1 gate.
- [ ] Qualify long-duration soak and sustained physical throughput separately
  from the completed bounded network/fake-printer workloads; see
  [qualification evidence](QUALIFICATION-2026-11-01.md).
- [x] Device-scoped test/retry/cancel/queued-job routes and native record/table cancellation/reprint review, explicit duplicate-risk consent and retry idempotency.
- [x] Implement admin document retention and bounded scheduled cleanup, default 365 days.
- [ ] Server-side job expiry and operational alerts.
- [ ] PostgreSQL integration and multi-node stress tests; migration/version management.
- [ ] Resolve upstream/cached qbit-build-parent interpolation warning for Maven 3.10.
- [x] Add native Printing home with scoped operational widgets and actionable links.
- [ ] Complete dashboard-standard live attention, URL scope, stale/retry and responsive/accessibility acceptance.

## Historical 0.1.1-rc.1 integration checkpoint

- [x] Verify current Java source: 19 tests passed, zero Checkstyle violations.
- [x] Preserve job outcome while retry creates a new job; reject cancellation after claim.
- [x] Expose cloud-queued jobs to the companion for visibility/cancellation before local receipt.

The Windows gate, MSI rebuild, installed UI acceptance, release evidence and fresh hardware submissions pending at this historical checkpoint are superseded by the newer records below and the Windows acceptance notes. Zebra is connected and both label format paths are physically confirmed.

- [ ] Qualify reboot/sign-in/service recovery and deployed-host behavior; no source-only or synthetic result substitutes for those checks.

## v0.1.3-rc.1 diagnostic documents

- [x] Share branded diagnostic generators and explicit stock/resolution profiles across native QQQ and device test-print entrypoints.
- [x] Verify source a6266fe: full Maven gate passed 28 tests with zero Checkstyle violations; exact-source build, CodeQL and security workflows passed.
- [x] Publish v0.1.3-rc.1 and verify its public JAR, POM and SHA256SUMS assets.
- [x] Installed Windows 0.1.7 passed all 16 UI checks; reviewed built-in preview bytes matched the three submitted documents.
- [x] Submit one Letter PDF to the laser, one 4 × 6-inch 300 dpi ZPL and one matching PDF to the Zebra through the installed pipe/device API/shared generator; all reached SPOOLED with the original paired database retained.
- [x] User confirmed the Letter laser page and the Zebra label containing the barcode, identifying the latter as the built-in ZPL output.
- [x] Correct the Zebra machine driver defaults from 4.09 × 2-inch Thermal Transfer to 4 × 6-inch Thermal Direct, restore/resume the printer, and confirm one fresh built-in PDF printed correctly. No application code fix was needed.
- [x] Verify published Windows 0.1.7 assets; all three built-in physical paths are confirmed: laser PDF, Zebra ZPL and Zebra PDF.
- [ ] Obtain explicit barcode scan and measured alignment confirmation; successful spooling is not physical acceptance.

- [x] Complete independent review after the five baseline security findings are remediated; current details are in SESSION-STATE.md.
- [ ] Complete remote deployment and production S3/IAM qualification; local native acceptance and isolated storage tests do not establish these.

## Real-time upgrade (active)

- [ ] Complete authenticated outbound WebSocket transport and automatic durable recovery; remove production job/control polling fallback.
- [ ] Verify concurrent control while large streamed documents download, bounds/cleanup, real concurrency and exact event replay.
- [ ] Verify native administrator limits forms, live policy delivery, admission overrides and configurable document sizes.
- [ ] Complete consistent sortable/expandable Windows Jobs and Printers tables.
- [ ] Run coordinated server/client/protocol gates and cross-runtime native integration before packaging/installing.
