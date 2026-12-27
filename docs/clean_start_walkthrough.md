# Clean End-to-End Walkthrough (Start Fresh with `B168_process` & `B330_process`)

This guide walks through the **exact, redundancy-free** build keeping **`Pr_B469_FileCount_Process` + `Pr_Sub_B469` + `CACHE_Scan_Results`**, starting with your first two real locations.

---

## 1. Verify Your Two Paths First (Takes 30 Seconds)

1. **`B168_process` (`/mnt/tc-msgbroker/protonwave/FluidTopic`, filter `*.zip`):**
   - Run on the Linux Atom server via SSH:
     ```bash
     ls -la /mnt/tc-msgbroker/protonwave/FluidTopic
     ls -la /mnt/tc-msgbroker/protonwave/FluidTopic/tmp 2>/dev/null
     ```
   - *Why files can appear in `tmp` while Boomi uses `FluidTopic`:* Usually either `FluidTopic/tmp` is a staging folder where another job writes temporarily before moving `.zip` files into `FluidTopic`, **or** `FluidTopic` is an NFS mount/symlink (`ls -ld`), **or** `B168_process`'s Legacy `Disk` Connection has a different hardcoded directory (`Disk` only overrides it if `Set Properties` sets `Document Property -> Disk -> Directory`). Use whichever exact path actually holds the files you want counted!

2. **`B330_process` (`mnt/SiebelFS_UAT/AlfrescoAttachmentsOutput/Metadata`, filter `*.properties.xml`):**
   - Open `B330_process` in Boomi and check its `SFTP` Connection (`Remote Directory`) and `Set Properties` (`SFTP -> Remote Directory`) to verify whether there is a **leading `/`** (`/mnt/SiebelFS_UAT/...`) or if it is relative to the SFTP user's chroot (`mnt/SiebelFS_UAT/...`). Put the exact same string in the CRT!

---

## 2. How to Think About Scaling to 20–30 Locations (Mental Model)

Think in **3 layers**—you never duplicate process logic per folder:
1. **All `DISK` paths (1, 5, or 30 folders)** -> Share **1 single `Route -> DISK` branch** (`scan_disk_directory.groovy`). Uses **0** Boomi Connection licenses.
2. **All `SFTP` servers (`SFTP_MFT_Legacy`, `SFTP_MQFTP_mqm`, etc.)** -> **1 `Route` branch per distinct SFTP Connection component** (NOT per folder!). If `SFTP_MFT_Legacy` has 10 folders, all 10 CRT rows reuse that single `Route -> SFTP_MFT_Legacy` branch.
3. **Different Runtimes (DEV / QA / PROD)** -> **1 single packaged process**, deployed to each environment with **Environment Extensions** (`CRT_Monitored_Locations`, Connections, and `Mail To`) switched per environment.

---

## 3. Clean Component Setup

### 3A. `CRT_Monitored_Locations` (Cross Reference Table)
Columns: `RowNum | ProcessName | Type | ConnectionKey | Directory | Filter | Threshold | Enabled`

Start with ONLY these 2 rows (edit leading `/` on Row 2 if needed after checking `B330_process`):

| RowNum | ProcessName | Type | ConnectionKey | Directory | Filter | Threshold | Enabled |
| :---: | :--- | :--- | :--- | :--- | :--- | :---: | :---: |
| `1` | `B168_process` | `DISK` | `DISK` | `/mnt/tc-msgbroker/protonwave/FluidTopic` | `*.zip` | `50` | `true` |
| `2` | `B330_process` | `SFTP_LEGACY` | `SFTP_MFT_Legacy` | `/mnt/SiebelFS_UAT/AlfrescoAttachmentsOutput/Metadata` | `*.properties.xml` | `50` | `true` |

> **Tip — Recursive Disk Scan:** In `Filter`, use `*.zip` for top-level files only, or prefix with `**/` (e.g. `**/*.zip` or `**/*`) on a `DISK` row to recursively count files inside all subdirectories! *(Do not use `**/` on a parent folder that contains `sent/` archives—point directly at `.../tmp` if counting staged files.)*

### 3B. Profiles & Document Cache
1. **`PROF_Dummy_FF`:** Flat File Profile (Delimited, 1 element: `dummy`).
2. **`PROF_ScanResult_JSON`:** JSON Profile imported from [`../config/prof_scan_result_example.json`](../config/prof_scan_result_example.json) (`rowNum`, `processName`, `mountLocation`, `fileCount`, `rowStyle`).
3. **`CACHE_Scan_Results`:**
   - Profile: `JSON` -> `PROF_ScanResult_JSON`
   - Index `IDX_RowNum`: Key = `rowNum`
   - **"Enforce one index entry per document": UNCHECKED**

### 3C. Shared Operations
1. **`OP_SFTP_Legacy_Get_Count` (`SFTP` -> `GET`):** SFTP Action = **`Get`** *(NEVER `Get and Delete`)*, File Filter = `*`, Matching = `Wildcards`, Max Files = **`0`**.
2. **`OP_Mail_IMAP_Send_HTML` (`Mail (IMAP)` -> `SEND`):** Body Content Type = **`text/html`**.

---

## 4. Clean Subprocess: `Pr_Sub_B469`

1. **`Start`** (`Data Passthrough`)
2. **`Set Properties`** (`Reset Scan Defaults` — **MUST be BEFORE `Branch (2)`!**):
   - `DPP_FILE_COUNT` = Static: `0`
   - `DPP_STATUS` = Static: `OK`
   - `DPP_ERROR_MSG` = Static: *(empty)*
   - `DPP_ROW_STYLE` = Static: *(empty)*
   - `DPP_DISPLAY_COUNT` = Static: `0`
3. **`Branch`** (`2` branches):
   - **Branch 1 (Scan Inside `Try/Catch` — Zero Redundancy!):**
     - **`Try/Catch`** (`All Errors`, Retry `0`) -> **`Try`** -> **1 Shared `Set Properties` (`Set Target Directory & Filter`):**
       - `Document Property -> Connectors -> Disk -> Directory` = `DPP_DIR` *(if using `Disk` Connector)*
       - `Document Property -> Connectors -> Disk -> File Filter` = `DPP_FILTER`
       - `Document Property -> Connectors -> SFTP -> Remote Directory` = `DPP_DIR`
       - `Document Property -> Connectors -> SFTP -> File Filter` = `DPP_FILTER`
       *(Safe to set both—Boomi connectors ignore properties for other connector types!)*
     - Connect to **`Route`** (`Dynamic Process Property: DPP_CONN_KEY`):
       - **`DISK`:** Either `Data Process` ([`../scripts/scan_disk_directory.groovy`](../scripts/scan_disk_directory.groovy), **`Groovy 2.4`**) -> **`Stop`** *(recommended for large `.zip` files—do NOT pass into `count_listed_files.groovy`)*, **OR** `Disk (Legacy)` Connector (`GET`, Delete = **UNCHECKED**, `Type = DISK_LEGACY`) -> connect to the shared Counter below.
       - **`SFTP_MFT_Legacy`** *(and each additional SFTP key)*: **`SFTP` Connector** (`Action: GET`, existing `SFTP` Connection, shared `OP_SFTP_Legacy_Get_Count`) -> connect to the shared Counter below.
       - **`Default`:** `Exception` (`Unknown ConnectionKey: {1}`, `{1}` = `DPP_CONN_KEY`).
     - **1 Shared Counter (All Connector branches merge here):**
       - *1-shape script option:* **`Data Process`** ([`../scripts/count_listed_files.groovy`](../scripts/count_listed_files.groovy), **`Groovy 2.4`**) -> **`Stop`**.
       - *0-script native option:* **`Message`** (`1` + `Enter`, **Combine = Checked**) -> **`Map`** (`PROF_CounterLine_FF` -> **`Count`** -> `Set DPP_FILE_COUNT`) -> **`Stop`**.
     - **`Catch`:** `Set Properties` (`DPP_STATUS` = Static `ERROR`, `DPP_ERROR_MSG` = `Document Property -> Meta Data -> Try/Catch Message`) -> **`Stop`**.
   - **Branch 2 (Highlight + Return JSON for Cache):**
     1. **`Decision`** (`Did Scan Error?`): `DPP_STATUS` `Equal To` Static `ERROR`
        - **`True`:** `Set Properties` (`DPP_DISPLAY_COUNT` = `Static: ERROR: ` + `DPP_ERROR_MSG`, `DPP_ROW_STYLE` = Static `background-color:#fde8e8;`) -> Step 2.
        - **`False`:** **`Decision`** (`Count > Threshold?`): `DPP_FILE_COUNT` **`Greater Than`** `DPP_THRESHOLD`
          - **`True`:** `Set Properties` (`DPP_DISPLAY_COUNT` = `DPP_FILE_COUNT`, `DPP_ROW_STYLE` = Static `background-color:#fef08a;font-weight:bold;`) -> Step 2.
          - **`False`:** `Set Properties` (`DPP_DISPLAY_COUNT` = `DPP_FILE_COUNT`, `DPP_ROW_STYLE` = Static *(empty)*) -> Step 2.
     2. **`Message`** (`Seed Dummy Doc`): static text **`ALL`** (no variables).
     3. **`Map`** (`MAP_Build_ScanResult_JSON`, `PROF_Dummy_FF` -> `PROF_ScanResult_JSON`):
        - Direct line: **`dummy` -> `rowNum`**
        - `Get Process Property` (`Dynamic Process Property`) -> Target:
          `DPP_PROCESS_NAME` -> `processName`, `DPP_DIR` -> `mountLocation`, `DPP_DISPLAY_COUNT` -> `fileCount`, `DPP_ROW_STYLE` -> `rowStyle`.
     4. **`Return Documents`**.

---

## 5. Clean Main Process: `Pr_B469_FileCount_Process`

1. **`Start`** (`No Data`) -> **`Set Properties`** (`Init Globals` — keep `Persist` **UNCHECKED** on all!):
   - `DPP_ROW_NUM` = Static: `1`
   - `DPP_HAS_RESULTS` = Static: `false`
   - `DPP_MAIL_FROM` = Static: `<your.email@company.com>`
   - `DPP_MAIL_TO` = Static: `<your.email@company.com>`
   - `DPP_MAIL_SUBJECT` (2 Parameters concatenated):
     1. `Static`: `Daily File Count Monitoring Report - `
     2. `Date/Time` -> `Current Date` -> Date Mask: `dd-MMM-yyyy` *(e.g. `28-Dec-2026`)*
2. **`Branch`** (`2` branches):
   - **Branch 1 (CRT Loop):**
     1. **`Set Properties`** (`Clear Row Name` — loop-back target!): `DPP_PROCESS_NAME` = Static *(empty)*
     2. **`Set Properties`** (`Lookup CRT Row` — `Cross Reference Lookup` on `CRT_Monitored_Locations`, Input `RowNum = DPP_ROW_NUM`) -> sets `DPP_PROCESS_NAME`, `DPP_LOC_TYPE`, `DPP_CONN_KEY`, `DPP_DIR`, `DPP_FILTER`, `DPP_THRESHOLD`, `DPP_ENABLED`.
     3. **`Decision`** (`More CRT Rows?`): `DPP_PROCESS_NAME` `Not Equal To` Static *(empty)*
        - **`False`** -> **`Stop`** *(jumps to Branch 2!)*
        - **`True`** -> **`Decision`** (`Is Enabled?`): `DPP_ENABLED` `Not Equal To` Static `false`
          - **`False`** -> Step 4 (`Increment Row Num`).
          - **`True`** -> **`Process Call`** (`Pr_Sub_B469`, **Wait = Checked**, Abort if fails = Unchecked) -> **`Branch` (`2` branches)**:
            - **Sub-Branch 1:** **`Set Properties`** (`DPP_HAS_RESULTS` = Static `true`) -> **`Add to Cache`** (`CACHE_Scan_Results`).
            - **Sub-Branch 2:** Step 4 (`Increment Row Num`).
     4. **`Data Process`** (`Increment Row Num`, [`../scripts/increment_row_num.groovy`](../scripts/increment_row_num.groovy), **`Groovy 2.4`**) -> **loop arrow BACK to `Clear Row Name`**.
   - **Branch 2 (Retrieve from Cache & Send Email):**
     1. **`Decision`** (`Any Rows Cached?`): `DPP_HAS_RESULTS` `Equal To` Static `true`
        - **`False`** -> `Message` (`No enabled locations found.`) -> `Mail (IMAP)` -> **`Stop`**.
        - **`True`** -> **`Retrieve from Cache`** (`CACHE_Scan_Results`, **Retrieve:** `IDX_RowNum`, **Keys -> `rowNum` = `Static: ALL`**, Fail if no documents = Unchecked).
     2. **`Message`** (`Build HTML Rows`, **Combine documents into a single message = CHECKED**):
        ```html
        <tr><td style="border:1px solid #d0d7de;padding:8px 10px;">{1}</td><td style="border:1px solid #d0d7de;padding:8px 10px;font-family:monospace;">{2}</td><td style="border:1px solid #d0d7de;padding:8px 10px;{4}">{3}</td></tr>
        ```
        Variables (`JSON Profile -> PROF_ScanResult_JSON`): `{1}`=`processName`, `{2}`=`mountLocation`, `{3}`=`fileCount`, `{4}`=`rowStyle`.
     3. **`Message`** (`Wrap Full HTML Email`, **Combine = Unchecked**):
        - Paste [`../templates/final_report_preview.html`](../templates/final_report_preview.html).
        - Replace the timestamp text `2026-12-28 06:00:00 IST` with **`{2}`**.
        - Replace the sample `<tr>...</tr>` rows inside `<tbody>...</tbody>` with **`{1}`**.
        - **Variables:**
          - `{1}` = `Current Data`
          - `{2}` = `Date/Time` -> `Current Date` -> Date Mask: `dd-MMM-yyyy HH:mm:ss z`
     4. **`Mail (IMAP)`** (`SEND`, `OP_Mail_IMAP_Send_HTML`, `Dynamic Operation Properties`: `From=DPP_MAIL_FROM`, `To=DPP_MAIL_TO`, `Subject=DPP_MAIL_SUBJECT`) -> **`Stop`**.

---

## 6. Run It Deployed (Avoid Test Mode Limits)
1. **Package & Deploy** `Pr_B469_FileCount_Process` to the target environment where those mounts/SFTPs live (e.g., DEV or UAT/QA—set `DPP_MAIL_TO` to your own email first!).
2. Go to **Manage -> Process Reporting -> Execute Process** -> run it.
3. Verify the email shows real counts for `B168_process` and `B330_process` before adding the next CRT rows!
