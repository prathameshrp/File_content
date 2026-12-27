# Technical Documentation: Boomi Daily File Count Monitoring Report (SFTP & Disk)

## 1. Overview
This integration automates daily monitoring of file counts across configured **Disk** (local/shared Linux mounts) and **SFTP** directories in Boomi. Every day on schedule, it scans each enabled directory, evaluates counts against per-directory thresholds, isolates connection/path errors per location, and emails a formatted HTML summary table (`Process Name | Mount Location | File Count`).

### Key Capabilities
- **Config-Driven Maintenance:** All monitored paths, filters, thresholds, and active flags live in a single Boomi Cross Reference Table (`CRT_Monitored_Locations`).
- **Read-Only Scanning:**
  - Disk directories use `Disk v2 (LIST)` (metadata only) or [`scan_disk_directory.groovy`](../scripts/scan_disk_directory.groovy) (read-only Java `File` listing, zero payload loading).
  - SFTP directories reuse existing `SFTP` (`Get`, **never** `Get and Delete`) or `SFTP v2 (QUERY)` connections.
- **Fault Isolation (`Try/Catch`):** If one SFTP server or directory path is unreachable, that location is flagged in the report without aborting the remaining locations.
- **Visual Alerting:**
  - `File Count > Threshold`: `File Count` cell highlighted **yellow** (`background-color:#fef08a;font-weight:bold;`) with normal text color.
  - `ERROR`: `File Count` cell shows `ERROR: <reason>` highlighted **soft red** (`background-color:#fde8e8;`).
- **Environment Topology Awareness:**
  - **DEV:** 1-node Atom.
  - **QA / Higher Environments:** 4-node Molecule cluster. A scheduled process runs on **one** node; therefore, Disk paths monitored on a Molecule should be shared mounts (NFS/NAS accessible across all 4 nodes), while node-local or external server folders should be scanned over SFTP.

---

## 2. Process Architecture

```mermaid
flowchart TD
    Start["Start (No Data / Schedule)"] --> Init["Set Properties: Init Globals (DPP_ROW_NUM = 1, DPP_HTML_ROWS, Mail Props)"]
    Init --> Branch["Branch (2 Branches)"]

    Branch -->|Branch 1: CRT Scan Loop| Clear["Set Properties: Clear DPP_PROCESS_NAME"]
    Clear --> Lookup["Set Properties: Cross Reference Lookup (CRT_Monitored_Locations by DPP_ROW_NUM)"]
    Lookup --> MoreRows{"Decision: DPP_PROCESS_NAME != empty?"}
    MoreRows -->|False| StopB1["Stop (End Loop -> Run Branch 2)"]
    MoreRows -->|True| Enabled{"Decision: DPP_ENABLED != false?"}
    Enabled -->|True| SubCall["Process Call: Pr_Sub_B469 (Wait = Checked)"]
    SubCall --> Inc["Data Process: increment_row_num.groovy"]
    Enabled -->|False| Inc
    Inc --> Clear

    Branch -->|Branch 2: Send HTML Report| Wrap["Message: Wrap HTML Table with DPP_HTML_ROWS"]
    Wrap --> Mail["Mail (IMAP) Connector: SEND (text/html)"]
    Mail --> StopB2["Stop"]
```

### Child Subprocess Flow (`Pr_Sub_B469`)

```mermaid
flowchart TD
    SubStart["Start (Data Passthrough)"] --> Reset["Set Properties: Reset Scan Defaults (DPP_FILE_COUNT = 0, DPP_STATUS = OK)"]
    Reset --> SubBranch["Branch (2 Branches)"]

    SubBranch -->|Branch 1: Scan| TryCatch["Try/Catch (All Errors)"]
    TryCatch -->|Try| SetTarget["Set Properties: Disk & SFTP Directory and Filter"]
    SetTarget --> Route{"Route by DPP_CONN_KEY"}
    Route -->|DISK| DiskScan["scan_disk_directory.groovy -> Stop (or Disk Connector -> Shared Counter)"]
    Route -->|SFTP Keys| SftpConn["SFTP Connector (Action = Get)"]
    SftpConn --> SharedCount["Shared Counter: count_listed_files.groovy (or Message + Map Count) -> Stop"]
    Route -->|Default| ErrEx["Exception: Unknown ConnectionKey"]
    TryCatch -->|Catch| CatchSet["Set Properties: DPP_STATUS = ERROR, DPP_ERROR_MSG"]

    SubBranch -->|Branch 2: Format & Append| ErrCheck{"Decision: DPP_STATUS == ERROR?"}
    ErrCheck -->|True| SetErr["Set Error Cell Style (Soft Red) & Message"]
    ErrCheck -->|False| ThreshCheck{"Decision: DPP_FILE_COUNT > DPP_THRESHOLD?"}
    ThreshCheck -->|True| SetWarn["Set Warning Cell Style (Yellow)"]
    ThreshCheck -->|False| SetOk["Set Normal Cell Style"]
    SetErr --> FmtRow["Message: Format HTML Row <tr>...</tr>"]
    SetWarn --> FmtRow
    SetOk --> FmtRow
    FmtRow --> Append["Set Properties: Append Row to DPP_HTML_ROWS"]
    Append --> Ret["Return Documents"]
```

---

## 3. Component Inventory

### Processes
| Component | Role | Start Shape |
| :--- | :--- | :--- |
| `Pr_B469_FileCount_Process` | Orchestrates CRT loop, calls subprocess per enabled row, wraps HTML email, and sends via `Mail (IMAP)`. | `No Data` |
| `Pr_Sub_B469` | Scans 1 Disk or SFTP path inside `Try/Catch`, evaluates threshold/error styling, and appends HTML `<tr>` to `DPP_HTML_ROWS`. | `Data Passthrough` |

### Cross Reference Table (`CRT_Monitored_Locations`)
Template CSV: [`config/crt_monitored_locations_example.csv`](../config/crt_monitored_locations_example.csv)

| Column | Required | Description / Allowed Values |
| :--- | :---: | :--- |
| `RowNum` | Yes | Contiguous integer index starting at `1` (`1, 2, 3, ...`). |
| `ProcessName` | Yes | Logical process/feed name shown in Column 1 of the email report. |
| `Type` | Yes | `DISK`, `SFTP_LEGACY`, or `SFTP_V2`. |
| `ConnectionKey` | Yes | Exact case-sensitive Route key (`DISK`, `SFTP_MQFTP_mqm`, etc.). |
| `Directory` | Yes | Full directory path to scan (no leading/trailing whitespace). |
| `Filter` | Yes | Wildcard file pattern (`*` for all files, `*.csv`, `.container.*`, etc.). |
| `Threshold` | Yes | Numeric threshold; counts strictly greater (`>`) trigger yellow cell highlighting. |
| `Enabled` | Yes | `true` or `false`. Set to `false` to pause monitoring without breaking `RowNum` sequence. |

### Connectors & Operations
| Component | Connector / Action | Key Configuration Notes |
| :--- | :--- | :--- |
| `Mail (IMAP)` Connection | `Mail (IMAP)` (Existing) | Uses configured Outbound SMTP host, port, auth, and TLS/SSL. |
| `OP_Mail_IMAP_Send_HTML` | `Mail (IMAP)` -> `SEND` | **Body Content Type:** `text/html`. `From`, `To`, `Subject` passed via `Dynamic Operation Properties`. |
| `CONN_Disk_Monitor` / `OP_Disk_v2_List` | `Disk v2` -> `LIST` | Read-only metadata listing; `Include Subdirectories` unchecked; `Max Files` unlimited (`0`). *(Or replaced by `scan_disk_directory.groovy`.)* |
| Existing `SFTP` Connections | `SFTP` (Legacy) -> `GET` | **SFTP Action:** `Get` (**never** `Get and Delete`). `Remote Directory` and `File Filter` overridden via `Document Property -> Connectors -> SFTP`. `Max Files`: `0`. |
| `OP_SFTP_v2_Query` (Optional) | `SFTP v2` -> `QUERY` | Metadata-only alternative for folders with multi-GB files; keep `Return Application Error Responses` unchecked. |

### Groovy Scripts (`Data Process` -> `Custom Scripting`)
| Script | Purpose | Groovy Version Compatibility |
| :--- | :--- | :--- |
| [`scripts/scan_disk_directory.groovy`](../scripts/scan_disk_directory.groovy) | Read-only local/NFS Disk file counter with wildcard support and Process Log output (`ExecutionUtil.getBaseLogger()`). | Groovy 1.5 & Groovy 2.4 |
| [`scripts/count_listed_files.groovy`](../scripts/count_listed_files.groovy) | Low-memory counter for `SFTP` / `SFTP_LEGACY` (`dataContext.getDataCount()`), or JSON metadata parser/filter for `Disk v2` / `SFTP v2`. | Groovy 1.5 & Groovy 2.4 |
| [`scripts/increment_row_num.groovy`](../scripts/increment_row_num.groovy) | Clears `DPP_LOC_NAME` / `DPP_PROCESS_NAME` guard and increments `DPP_ROW_NUM` by `1` for the CRT loop. | Groovy 1.5 & Groovy 2.4 |

### Dynamic Process Properties (`DPP_*`) Reference
> **Important:** Keep **"Persist this property" UNCHECKED** on all `DPP_*` properties below so every daily run starts clean.

| Property Name | Scope / Purpose |
| :--- | :--- |
| `DPP_ROW_NUM` | Current CRT `RowNum` index (initialized to `1`, incremented each iteration). |
| `DPP_PROCESS_NAME` | Populated from CRT `ProcessName`; cleared before each lookup to detect end-of-table. |
| `DPP_LOC_TYPE` | Populated from CRT `Type` (`DISK`, `SFTP_LEGACY`, `SFTP_V2`). |
| `DPP_CONN_KEY` | Populated from CRT `ConnectionKey`; drives the `Route` shape in `Pr_Sub_B469`. |
| `DPP_DIR` | Populated from CRT `Directory`; target folder path. |
| `DPP_FILTER` | Populated from CRT `Filter`; wildcard pattern (`*`, `*.csv`). |
| `DPP_THRESHOLD` | Populated from CRT `Threshold`; numeric warning threshold. |
| `DPP_ENABLED` | Populated from CRT `Enabled` (`true`/`false`). |
| `DPP_FILE_COUNT` | Reset to `0` before Branch 1; updated by Disk/SFTP counter script. |
| `DPP_STATUS` | Reset to `OK`; set to `ERROR` in `Catch` block on failure. |
| `DPP_ERROR_MSG` | Captures `Meta Data -> Try/Catch Message` when a scan fails. |
| `DPP_DISPLAY_COUNT` | Either `DPP_FILE_COUNT` or `ERROR: <DPP_ERROR_MSG>`. |
| `DPP_ROW_STYLE` | Empty (`OK`), `background-color:#fef08a;font-weight:bold;` (`> Threshold`), or `background-color:#fde8e8;` (`ERROR`). |
| `DPP_HTML_ROWS` | Accumulates all formatted `<tr>...</tr>` HTML table rows across iterations. |
| `DPP_MAIL_FROM`, `DPP_MAIL_TO`, `DPP_MAIL_SUBJECT` | Email routing properties mapped into `Mail (IMAP)` `Dynamic Operation Properties`. |

---

## 4. Operations & Maintenance Runbook

### Adding, Modifying, or Pausing a Monitored Location
1. Open **`CRT_Monitored_Locations`** in Boomi Build (or update via **Environment Extensions** if extended per environment).
2. To **add** a location: append the next sequential `RowNum` (`N+1`) and fill all 8 columns (use `*` in `Filter` if counting all files).
3. To **pause/remove** a location: set `Enabled` to **`false`** rather than deleting a middle row (keeps `RowNum` contiguous `1..N`).
4. If editing in Build, create a new Packaged Component version and redeploy to the target environment.

### Adding a New SFTP Server Connection
1. Open `Pr_Sub_B469` -> inside `Try/Catch` -> **`Route`** (`DPP_CONN_KEY`), add a new Route Value matching the exact `ConnectionKey` string used in `CRT_Monitored_Locations`.
2. Connect that new Route branch to:
   `Set Properties (SFTP Remote Directory & File Filter)` -> `SFTP Connector (Action: GET, new SFTP Connection, shared OP_SFTP_Legacy_Get_Count)` -> `Data Process (count_listed_files.groovy)` -> `Stop`.

---

## 5. Deployment, Environment Extensions & Daily Scheduling

### Step 5.1: Configure Environment Extensions (DEV vs. QA vs. PROD)
In `Pr_B469_FileCount_Process` -> **Extensions** tab:
1. **Cross Reference Tables:** Extend `CRT_Monitored_Locations` so DEV, QA, and PROD can maintain environment-specific paths, connection keys, and thresholds without separate processes.
2. **Connections:** Extend `Mail (IMAP)` and SFTP Connections if hosts/credentials differ across environments.
3. **Process Properties:** Dynamic Process Properties (`DPP_*`) are not directly extensible; to make `From`, `To`, and `Subject` configurable per environment in **Manage -> Atom Management -> Environment Extensions**, create a **Process Property** component (e.g., `PP_Monitoring_Config`), mark its fields **Extensible**, and assign `DPP_MAIL_FROM` / `DPP_MAIL_TO` / `DPP_MAIL_SUBJECT` from it in `Init Globals`.

### Step 5.2: Package, Deploy & Run Full Scans
1. Click **Create Packaged Component** on `Pr_B469_FileCount_Process` (includes `Pr_Sub_B469`, CRT, Connections, Operations, and scripts).
2. Deploy to the target Environment (**DEV** 1-node Atom, then **QA** / **PROD** 4-node Molecule).
3. To run an uncapped manual scan: **Manage -> Process Reporting -> Execute Process** -> select the deployed Atom/Molecule and `Pr_B469_FileCount_Process`.

> **Why Test via Deployed Execution?** Boomi Build **Test Mode** enforces a strict **100-document / 10 MB** data cap per run, which truncates large folder scans. Deployed executions via **Process Reporting** have no Test Mode cap.

### Step 5.3: Schedule Daily Execution
1. Go to **Manage -> Atom Management** -> select your target **Atom / Molecule**.
2. Open **Deployed Processes** -> click the gear/dropdown next to `Pr_B469_FileCount_Process` -> **Edit Schedules**.
3. Click **Add**, set the schedule type (e.g., **Daily** at your chosen time and Atom timezone, or **Advanced** cron expression), and **Save**.

---

## 6. Troubleshooting Guide

| Symptom | Likely Cause | Fix |
| :--- | :--- | :--- |
| Email shows raw `<html><table>...` tags | `Mail (IMAP)` Operation `Body Content Type` is `text/plain`. | Set `Body Content Type` to `text/html` in `OP_Mail_IMAP_Send_HTML` and verify `Dynamic Operation Properties` doesn't override it. |
| File count is `0` or truncated in Build **Test Mode** | Boomi Test Mode hit its **100-document / 10 MB** cap. | Disable heavy rows (`Enabled = false`) for small canvas tests, or deploy and run via **Process Reporting -> Execute Process**. |
| `Unknown ConnectionKey` error in table | `ConnectionKey` in CRT doesn't exactly match a `Route` value (case-sensitive). | Match exact spelling/casing in both `CRT_Monitored_Locations` and `Route` in `Pr_Sub_B469`. |
| `File Count` is `0` even when deployed | `Reset Scan Defaults` placed on Branch 2 instead of before `Branch (2)`, leading/trailing space in CRT `Directory`/`Filter`, or `Wait for process to complete` unchecked on `Process Call`. | Place `Reset Scan Defaults` before `Branch (2)`, trim CRT values, and check `Wait = Checked` on `Process Call`; inspect `count_listed_files` / `scan_disk_directory` lines in **Process Log**. |
| Disk directory shows `Directory does not exist` on Molecule | Path exists only on one local server node instead of a shared NFS/NAS mount. | Move monitored path to shared storage mounted on all Molecule nodes, or monitor that server via SFTP. |
