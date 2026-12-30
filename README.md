# Boomi Daily File Count Monitoring Report (SFTP & Disk)

Reference guides, templates, and scripts for building a config-driven Boomi Integration process that scans configured SFTP and Disk directories, aggregates file counts, highlights threshold breaches, and sends a daily HTML report.

> **Security Note:** This repository intentionally contains **only generic templates, guides, and scripts**. Never commit internal hostnames, IP addresses, directory paths, usernames, passwords, or real email addresses.

---

## Contents

- [`docs/jsch_ssh_sftp_guide.md`](docs/jsch_ssh_sftp_guide.md) — **Final JSch Architecture (QA -> PROD + SFTP):** 4-shape Boomi setup using `JSch` SSH `find` + SFTP `ls` and HTML builder.
- [`docs/error_handling_and_test_cases.md`](docs/error_handling_and_test_cases.md) — **Process Property Credentials, Senior-Grade Error Handling & Test Cases:** Extensible `PP_FileCount_Config`, Main + Subprocess `Try/Catch`/`Notify`/`Exception` patterns, and 7 executable test cases.
- [`docs/TECHNICAL_DOCUMENTATION.md`](docs/TECHNICAL_DOCUMENTATION.md) — **Complete Technical Documentation:** Architecture diagrams, component inventory, `DPP_*` reference, maintenance runbook, Extensions/Schedule deployment guide, and troubleshooting.
- [`docs/clean_start_walkthrough.md`](docs/clean_start_walkthrough.md) — **Clean Start-to-Finish Walkthrough:** Subprocess + Document Cache rebuild starting with `B168_process` and `B330_process`.
- [`docs/fast_single_process_rebuild.md`](docs/fast_single_process_rebuild.md) — **Fastest Bulletproof Setup (1 Process, 0 Cache, 0 Maps):** Consolidated single-process rebuild for quick deployment.
- [`docs/implementation_plan.md`](docs/implementation_plan.md) — Architecture diagram, locked-in design decisions, and 6-chunk roadmap.
- [`docs/chunk1_mail_imap_setup.md`](docs/chunk1_mail_imap_setup.md) — Chunk 1 guide: workspace setup, `Mail (IMAP)` connection fields, `Set Properties`, `Dynamic Operation Properties`, and HTML email test.
- [`docs/chunk2_disk_v2_setup.md`](docs/chunk2_disk_v2_setup.md) — Chunk 2 guide: read-only `Disk v2 (LIST)` file count scan with 0-file branch handling.
- [`docs/chunk3_sftp_v2_setup.md`](docs/chunk3_sftp_v2_setup.md) — Chunk 3 guide: read-only `SFTP v2 (QUERY)` file count scan.
- [`docs/chunk4_multi_location_setup.md`](docs/chunk4_multi_location_setup.md) — Chunk 4 guide (JSON config approach): routing, `Try/Catch`, and JSON aggregation.
- [`docs/chunk4_crt_and_legacy_sftp_guide.md`](docs/chunk4_crt_and_legacy_sftp_guide.md) — Cross Reference Table (`CRT_Monitored_Locations`) setup + reusing existing legacy `SFTP` connections.
- [`docs/end_to_end_crt_and_cache_guide.md`](docs/end_to_end_crt_and_cache_guide.md) — **Final Low-Code Blueprint:** CRT loop + kept Disk NIO script + Document Cache (`CACHE_Scan_Results`) + zero-script HTML email (`Process Name | Mount Location | File Count`).
- [`docs/chunk4_crt_grouped_architecture.md`](docs/chunk4_crt_grouped_architecture.md) — Alternative single-pass Disk + grouped SFTP architecture notes.
- [`config/prof_scan_result_example.json`](config/prof_scan_result_example.json) — Sample JSON to import `PROF_ScanResult_JSON` for Document Cache.
- [`config/crt_monitored_locations_example.csv`](config/crt_monitored_locations_example.csv) — CSV template to import into `CRT_Monitored_Locations`.
- [`config/locations_example.json`](config/locations_example.json) — Example JSON location config schema.
- [`scripts/collect_crt_row.groovy`](scripts/collect_crt_row.groovy) — Collects each enabled CRT row into `DPP_CRT_ROWS_JSON` during the CRT loop.
- [`scripts/scan_all_disk_locations.groovy`](scripts/scan_all_disk_locations.groovy) — Scans **all** `DISK` paths from `DPP_CRT_ROWS_JSON` in a single execution.
- [`scripts/split_sftp_rows.groovy`](scripts/split_sftp_rows.groovy) — Emits `SFTP` rows sorted/grouped by `connectionKey`.
- [`scripts/init_crt_scan_props.groovy`](scripts/init_crt_scan_props.groovy) — Normalizes CRT row `DPP_*` properties and resets counters in `Pr_Sub_B469`.
- [`scripts/increment_row_num.groovy`](scripts/increment_row_num.groovy) — Clears `DPP_LOC_NAME` / `DPP_PROCESS_NAME` and increments `DPP_ROW_NUM` for the CRT loop.
- [`scripts/format_and_append_row.groovy`](scripts/format_and_append_row.groovy) — Formats one HTML `<tr>` row (yellow cell highlight on threshold breach, soft red on error) and appends to `DPP_HTML_ROWS`.
- [`scripts/calc_execution_duration.groovy`](scripts/calc_execution_duration.groovy) — Computes elapsed execution time from `DPP_START_TIME_STR` into `DPP_EXECUTION_DURATION`.
- [`scripts/jsch_scan_single_directory.groovy`](scripts/jsch_scan_single_directory.groovy) — **Minimal Drop-In Replacement:** Replaces only the `DISK` shape inside `B469_SUB_Daily_FileCount_Monitoring_Scan` with JSch SSH `find | wc -l` (everything else stays unchanged).
- [`scripts/jsch_collect_file_counts.groovy`](scripts/jsch_collect_file_counts.groovy) — Unified JSch collector (SSH `find | wc -l` + SFTP `ChannelSftp.ls` metadata-only) with 1-session-per-server grouping and scan deduplication.
- [`scripts/jsch_build_html_report.groovy`](scripts/jsch_build_html_report.groovy) — Builds the full styled HTML report (timestamp, execution time, yellow threshold cell, red error cell, greeting, signature).
- [`scripts/split_enabled_locations.groovy`](scripts/split_enabled_locations.groovy) — Splits config JSON array into 1 document per enabled location.
- [`scripts/parse_location_config.groovy`](scripts/parse_location_config.groovy) — Sets per-location `DPP_*` properties and resets counters.
- [`scripts/scan_disk_directory.groovy`](scripts/scan_disk_directory.groovy) — Read-only Java NIO Disk directory counter with wildcard filter support.
- [`scripts/count_listed_files.groovy`](scripts/count_listed_files.groovy) — Groovy 2.4 script for `Data Process` to count files from `Disk v2 (LIST)` / `SFTP v2 (QUERY)` metadata (with wildcard filtering).
- [`scripts/append_location_result.groovy`](scripts/append_location_result.groovy) — Calculates `% of threshold` and status (`OK`/`WARNING`/`ERROR`) and appends to `DPP_ALL_RESULTS_JSON`.
- [`templates/chunk1_test_email.html`](templates/chunk1_test_email.html) — Sample HTML email body for Chunk 1 testing.
- [`templates/final_report_preview.html`](templates/final_report_preview.html) — Sample final HTML report preview (`Process Name | Mount Location | File Count`, with threshold breach and error highlighting).

---

## Key Architecture Notes & Boomi Gotchas

1. **4-Node Molecule vs. Local Disk Directories:**
   - In a multi-node Molecule, only **one** node executes a scheduled process run.
   - `Disk v2` works seamlessly for **shared storage (NFS/EFS/NAS)** mounted identically across all nodes.
   - If a directory lives only on the local disk of a specific Linux server, scan that server over **`SFTP v2`** instead of `Disk v2`.
2. **Never Use `GET` Just to Count Files:**
   - Standard `Get` downloads entire file contents into Atom memory (risking OutOfMemory errors on large files) and risks deleting files if *"Delete files after reading"* is enabled.
   - Always use **`Disk v2` (`LIST`)** and **`SFTP v2` (`QUERY`)** for read-only metadata listing.
3. **Config-Driven Multi-Server Pattern:**
   - Maintain a single JSON location list (`locationName`, `type`, `connectionKey`, `directory`, `filter`, `threshold`, `enabled`).
   - Use a **`Route`** shape on `connectionKey` for your distinct SFTP Connections, then merge back into one shared counting/aggregation path. Adding or removing a directory becomes a 1-line config change.
4. **Resilient Per-Location Error Handling:**
   - Wrap each directory scan in **`Try/Catch`** so an unreachable SFTP server or missing folder records an `ERROR` row in the HTML table instead of aborting the entire daily report.
