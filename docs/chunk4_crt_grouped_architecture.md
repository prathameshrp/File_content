# Chunk 4 (Optimized): Single CRT Read Loop + Single-Pass Disk Scan + Grouped SFTP

This guide explains:
1. **Does batching multiple directories into a single `SFTP` shape beat running it per location?**
2. **How to build the CRT-first loop** (`RowNum = 1..N` read once in memory), followed by **1 single Disk scan execution**, and **grouped SFTP scanning**.

---

## 1. Architecture Trade-off: Single SFTP Connector Batch vs. Per-Location Execution

### For DISK: **YES — 1 single execution is strictly better!**
Because Disk directories sit on the Atom's filesystem (no network login handshake), a single `Data Process` ([`../scripts/scan_all_disk_locations.groovy`](../scripts/scan_all_disk_locations.groovy)) scans **every `DISK` row in the CRT in one shot** (~20 ms total) with per-folder `try/catch`!

### For SFTP: What actually happens in Boomi if you send 5 folders into 1 `SFTP` Connector shape at once?
1. **Network reality:** An SFTP server can only `ls` one directory per request (unless recursively scanning `/`, which is slow and unsafe). Boomi's legacy `SFTP` connector does not maintain a persistent multi-folder session pool across requests anyway—each directory still issues its own SFTP directory read.
2. **Two big traps if you batch 5 different directories into 1 `SFTP (GET)` shape:**
   - **Trap A (0-file folders & filter collisions):** If folder B has `0` files, `SFTP` outputs `0` documents for B. Worse, if two CRT rows watch the *same* folder with different filters (`*.csv` vs `*.xml`), a single batched output cannot tell which row an output file belonged to unless you re-filter in Groovy.
   - **Trap B (Mixed errors):** If 1 of the 5 folders doesn't exist while 4 succeed, correlating which exact CRT row threw the error across `Try` + `Catch` is brittle.
3. **Best-of-Both-Worlds Design (Used Below):**
   - **Read the CRT ONCE** in a fast loop (`< 0.2s`, no SFTP calls inside the CRT loop!).
   - **Scan ALL Disk paths in 1 single Groovy shape** (`scan_all_disk_locations.groovy`).
   - **Sort SFTP rows by `ConnectionKey`** and scan each SFTP row inline with **`Flow Control (Run each document individually)`** + **`Try/Catch`** (eliminating child `Process Call` overhead while keeping 100% accurate 0-file tracking, wildcard filters, and per-folder `ERROR` rows!). For ~20–25 SFTP locations on a daily job, this finishes in ~15–40 seconds cleanly.

---

## 2. Process Flow in `Pr_B469_FileCount_Process` (3 Clean Branches)

1. **`Start`** (`No Data`) -> **`Set Properties`** (`Init Globals`):
   - `DPP_ROW_NUM` = Static: `1`
   - `DPP_DEFAULT_THRESHOLD` = Static: `100`
   - `DPP_CRT_ROWS_JSON` = Static: `[]`
   - `DPP_ALL_RESULTS_JSON` = Static: `[]`
   - `DPP_MAIL_FROM` / `DPP_MAIL_TO` / `DPP_MAIL_SUBJECT`

2. **`Branch`** (`Number of Branches`: `3`):

### Branch 1 — Read CRT Table Entries One-by-One into Memory (Fast, No I/O)
1. **`Set Properties`** (`Lookup CRT Row` — loop-back target):
   - Use **`Cross Reference Lookup`** (`CRT_Monitored_Locations`, match `RowNum = DPP_ROW_NUM`) to set `DPP_LOC_NAME`, `DPP_LOC_TYPE`, `DPP_CONN_KEY`, `DPP_DIR`, `DPP_FILTER`, `DPP_THRESHOLD`, `DPP_ENABLED`.
2. **`Decision`** (`More CRT Rows?`): `DPP_LOC_NAME` `Not Equal To` Static *(empty)*
   - **`False`** -> **`Stop`** *(Finished reading CRT! Boomi now moves to Branch 2.)*
   - **`True`** -> **`Decision`** (`Is Enabled?`): `DPP_ENABLED` `Not Equal To` Static `false`
     - **`True` (Enabled)** -> **`Data Process`** (`Collect CRT Row`, **`Groovy 2.4`**: [`../scripts/collect_crt_row.groovy`](../scripts/collect_crt_row.groovy)) -> connect to `Increment Row Num` (step 3).
     - **`False` (Disabled)** -> connect directly to `Increment Row Num` (step 3).
3. **`Data Process`** (`Increment Row Num`, **`Groovy 2.4`**: [`../scripts/increment_row_num.groovy`](../scripts/increment_row_num.groovy)):
   - **Drag the arrow from `Increment Row Num` BACK to `Lookup CRT Row`!**

### Branch 2 — Scan ALL Disk Locations in 1 Single Execution
1. **`Data Process`** (`Scan All Disk Locations`, **`Groovy 2.4`**: [`../scripts/scan_all_disk_locations.groovy`](../scripts/scan_all_disk_locations.groovy)) -> **`Stop`**.
   - *(Reads `DPP_CRT_ROWS_JSON`, scans every `DISK` row once, and writes all results into `DPP_ALL_RESULTS_JSON`!)*

### Branch 3 — Scan Grouped SFTP Locations + Send Report
Use a nested **`Branch`** (`Number of Branches`: `2`) on Branch 3:
- **Branch 3A (Scan SFTP Rows Grouped by ConnectionKey):**
  1. **`Data Process`** (`Split & Group SFTP Rows`, **`Groovy 2.4`**: [`../scripts/split_sftp_rows.groovy`](../scripts/split_sftp_rows.groovy))
  2. **`Flow Control`** (`Parallel Processing: None`, **`Run each document individually` = Checked**)
  3. **`Data Process`** (`Parse Location Config`, **`Groovy 2.4`**: [`../scripts/parse_location_config.groovy`](../scripts/parse_location_config.groovy))
  4. **`Branch`** (`2` branches):
     - **Sub-Branch 1:** **`Try/Catch`** (`All Errors`) -> **`Route`** by `DPP_CONN_KEY`:
       - Each legacy SFTP key (e.g. `SFTP_MQFTP_mqm`) -> **`Set Properties`** (`SFTP -> Remote Directory = DPP_DIR`, `SFTP -> File Filter = DPP_FILTER`) -> **`SFTP` Connector (`Action: Get`, shared `OP_SFTP_Legacy_Get_Count`)** -> **`Data Process`** (`count_listed_files.groovy`, **`Groovy 2.4`**) -> **`Stop`**.
       - `Default` -> **`Exception`** (`Unknown ConnectionKey: {1}`)
       - **`Catch` path:** **`Set Properties`** (`DPP_STATUS = ERROR`, `DPP_ERROR_MSG = Meta Data -> Try/Catch Message`) -> **`Stop`**.
     - **Sub-Branch 2:** **`Data Process`** (`Append Result`, **`Groovy 2.4`**: [`../scripts/append_location_result.groovy`](../scripts/append_location_result.groovy)) -> **`Stop`**.
- **Branch 3B (Send Combined Report):**
  - `Message` (`<pre>{1}</pre>` where `{1}` = `DPP_ALL_RESULTS_JSON`) -> `Mail (IMAP)` -> `Stop`.
