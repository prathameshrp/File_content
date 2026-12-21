# Complete End-to-End Guide: CRT + Document Cache + Low-Code HTML Email

This is the consolidated, from-start blueprint combining:
1. **Cross Reference Table (`CRT_Monitored_Locations`)** — single table for all Disk & SFTP paths.
2. **Kept Disk NIO Script (`scan_disk_directory.groovy`)** — zero file-download overhead, no 20 Disk Connections.
3. **Document Cache (`CACHE_Scan_Results`)** — replaces storing growing JSON strings in a `DPP`.
4. **Native Boomi Low-Code** — uses `Decision`, `Map`, and `Message (Combine = Checked)` to build the final **`Process Name | Mount Location | File Count`** HTML email (with row highlighting when `File Count > Threshold` or on `ERROR`).

---

## Step 1: Create the Supporting Components (One-Time Setup)

### 1A. Cross Reference Table (`CRT_Monitored_Locations`)
1. In `File_Count_Monitoring/Config`, create a **Cross Reference Table** named `CRT_Monitored_Locations`.
2. Add **8 columns**:
   `RowNum` | `ProcessName` | `Type` | `ConnectionKey` | `Directory` | `Filter` | `Threshold` | `Enabled`
3. Click **Import CSV** and import [`../config/crt_monitored_locations_example.csv`](../config/crt_monitored_locations_example.csv) (then edit with your real rows).
   - **Rule:** Keep `RowNum` contiguous (`1, 2, 3, ...`). To pause/remove a row in the middle, set `Enabled` to `false`.
   - `Type` values: `DISK` or `SFTP_LEGACY` (or `SFTP_V2`).
   - `ConnectionKey`: `DISK` for all disk rows, or the exact Route name for each SFTP Connection (e.g., `SFTP_MQFTP_mqm`).

### 1B. JSON Profile (`PROF_ScanResult_JSON`)
1. In `File_Count_Monitoring`, create a **JSON Profile** named `PROF_ScanResult_JSON`.
2. Click **Import** -> paste [`../config/prof_scan_result_example.json`](../config/prof_scan_result_example.json) -> finish wizard.
   - Verify all 5 fields (`rowNum`, `processName`, `mountLocation`, `fileCount`, `rowStyle`) are **Character** type.

### 1C. Document Cache (`CACHE_Scan_Results`)
1. Create a **Document Cache** component named `CACHE_Scan_Results`.
2. **Profile Type:** `JSON` -> **Profile:** `PROF_ScanResult_JSON`.
3. Under **Indexes**, click **`+` Add Index**:
   - **Index Name:** `IDX_RowNum`
   - **Add Key:** Select `rowNum` element from `PROF_ScanResult_JSON`.
   - **Leave "Enforce one index entry per document" UNCHECKED** (good safety habit).
4. **Save and Close**.

### 1D. Shared Dummy Flat File Profile (for `Map` shapes)
1. Create a **Flat File Profile** named `PROF_Dummy_FF` (1 element: `dummy`, Delimited). *(Used only as a source trigger for `Map` shapes so Boomi maps `DPP_*` properties cleanly with zero scripts.)*

---

## Step 2: Update Subprocess (`Pr_Sub_B469`)

1. **`Start`** (`Data Passthrough`)

2. **`Set Properties`** (`Reset Scan Defaults` — only 1 shape needed since `Filter` and `Threshold` are always populated in CRT!):
   - `DPP_FILE_COUNT` = Static: `0`
   - `DPP_STATUS` = Static: `OK`
   - `DPP_ERROR_MSG` = Static: *(empty)*
   - `DPP_ROW_STYLE` = Static: *(empty)*

3. **`Branch`** (`Number of Branches`: `2`):

   #### Subprocess Branch 1 (Scan Inside `Try/Catch`)
   - **`Try/Catch`** (`Failure Trigger`: `All Errors`, `Retry`: `0`):
     - **`Try` -> `Route`** (`Route By`: `Dynamic Process Property: DPP_CONN_KEY`):
       - **`DISK`:** `Data Process` (`scan_disk_directory.groovy`, **`Groovy 2.4`**) -> `Stop`
       - **Each SFTP ConnectionKey (e.g., `SFTP_MQFTP_mqm`):**
         1. `Set Properties`: `Document Property -> Connectors -> SFTP -> Remote Directory` = `DPP_DIR`, `File Filter` = `DPP_FILTER`
         2. `SFTP` Connector (`Action: GET`, existing `SFTP` Connection, shared `OP_SFTP_Legacy_Get_Count` with SFTP Action = **`Get`**—never `Get and Delete`!)
         3. `Data Process` (`count_listed_files.groovy`, **`Groovy 2.4`**) -> `Stop`
       - **`Default`:** `Exception` shape (`Unknown ConnectionKey: {1}`)
     - **`Catch`:**
       - `Set Properties`: `DPP_STATUS` = Static `ERROR`, `DPP_ERROR_MSG` = `Document Property -> Meta Data -> Try/Catch Message` -> `Stop`.

   #### Subprocess Branch 2 (Evaluate Highlight + Store into Document Cache — 0 Scripts!)
   1. **`Decision`** (`Did Scan Error?`): `DPP_STATUS` `Equal To` Static `ERROR`
      - **`True`:** `Set Properties`:
        - `DPP_DISPLAY_COUNT`: Parameter 1 = Static `ERROR: `, Parameter 2 = `DPP_ERROR_MSG`
        - `DPP_ROW_STYLE` = Static `background-color:#fde8e8;color:#991b1b;`
      - **`False`:** **`Decision`** (`Count > Threshold?`): `DPP_FILE_COUNT` **`Greater Than`** `DPP_THRESHOLD`
        - **`True`:** `Set Properties`:
          - `DPP_DISPLAY_COUNT` = `DPP_FILE_COUNT`
          - `DPP_ROW_STYLE` = Static `background-color:#fef08a;color:#854d0e;font-weight:bold;`
        - **`False`:** `Set Properties`:
          - `DPP_DISPLAY_COUNT` = `DPP_FILE_COUNT`
          - `DPP_ROW_STYLE` = Static *(empty)*
   2. *(All 3 paths merge into)* **`Message`** shape (`Seed Dummy Doc`): static text `ALL` (no variables needed — ensures 1 valid doc enters the Map even if SFTP returned 0 docs, and gives every cached row the shared index key `ALL` so `Retrieve from Cache` can pull all rows at once!).
   3. **`Map`** shape (`MAP_Build_ScanResult_JSON`):
      - **Source Profile:** `PROF_Dummy_FF` | **Target Profile:** `PROF_ScanResult_JSON`
      - Connect **`dummy` (Source) -> `rowNum` (Target)** directly (having at least 1 Source-to-Target link guarantees Boomi outputs 1 JSON document!).
      - Use **Map Function -> `Properties -> Get Process Property`** (`Dynamic Process Property`) to map:
        - `DPP_PROCESS_NAME` -> `processName`
        - `DPP_DIR` -> `mountLocation`
        - `DPP_DISPLAY_COUNT` -> `fileCount`
        - `DPP_ROW_STYLE` -> `rowStyle`
      - *(Why `Map` instead of `Message` for JSON? `Map` automatically escapes quotes, backslashes, and newlines inside error messages!)*
   4. **`Return Documents`** shape right after `MAP_Build_ScanResult_JSON`. *(Returning the JSON doc to the Main Process ensures `Add to Cache` and `Retrieve from Cache` run in the **exact same process scope** and gives `Process Call` an outgoing arrow!)*

---

## Step 3: Update Main Process (`Pr_B469_FileCount_Process`)

1. **`Start`** (`No Data`) -> **`Set Properties`** (`Init Globals`):
   - `DPP_ROW_NUM` = Static: `1`
   - `DPP_HAS_RESULTS` = Static: `false`
   - `DPP_MAIL_FROM` / `DPP_MAIL_TO` / `DPP_MAIL_SUBJECT`

2. **`Branch`** (`Number of Branches`: `2`):

   #### Main Branch 1 (CRT Read & Scan Loop)
   1. **`Set Properties`** (`Clear Row Name` — loop-back target!):
      - `DPP_PROCESS_NAME` = Static: *(empty)*
   2. **`Set Properties`** (`Lookup CRT Row` — `Cross Reference Lookup` on `CRT_Monitored_Locations` matching `RowNum = DPP_ROW_NUM`):
      - `DPP_PROCESS_NAME` <- `ProcessName`
      - `DPP_LOC_TYPE` <- `Type`
      - `DPP_CONN_KEY` <- `ConnectionKey`
      - `DPP_DIR` <- `Directory`
      - `DPP_FILTER` <- `Filter`
      - `DPP_THRESHOLD` <- `Threshold`
      - `DPP_ENABLED` <- `Enabled`
   3. **`Decision`** (`More CRT Rows?`): `DPP_PROCESS_NAME` `Not Equal To` Static *(empty)*
      - **`False`** -> **`Stop`** *(All rows scanned! Boomi now executes Main Branch 2.)*
      - **`True`** -> **`Decision`** (`Is Enabled?`): `DPP_ENABLED` `Not Equal To` Static `false`
        - **`True`:** **`Process Call`** (`Pr_Sub_B469`, Wait = **Checked**, Abort if fails = **Unchecked**). *(Because `Pr_Sub_B469` ends with `Return Documents`, `Process Call` has a normal outgoing arrow!)*
          - Connect `Process Call` -> **`Branch`** (`Number of Branches`: `2`):
            - **Sub-Branch 1:** **`Set Properties`** (`DPP_HAS_RESULTS` = Static: `true`) -> **`Add to Cache`** (`CACHE_Scan_Results`).
            - **Sub-Branch 2:** Connect directly to **Step 4** (`Increment DPP_ROW_NUM`).
        - **`False`:** Connect directly to **Step 4** (`Increment DPP_ROW_NUM`).
   4. **Increment `DPP_ROW_NUM` (0-Script `Map` OR `increment_row_num.groovy`):**
      - *Low-code `Map` way:* `Message` (`1`) -> `Map` (`PROF_Dummy_FF` -> `PROF_Dummy_FF`) using **Map Function `Numeric -> Math Add`** (`Get DPP_ROW_NUM` + `Static 1` -> `Set DPP_ROW_NUM`).
      - *Or keep `increment_row_num.groovy` if you prefer 1 shape without dummy profiles.*
      - **Drag output arrow BACK to `Clear Row Name`!**

   #### Main Branch 2 (Build Final HTML Email from Document Cache — 0 Scripts!)
   1. **`Decision`** (`Any Rows Cached?`): `DPP_HAS_RESULTS` `Equal To` Static `true`
      - **`False` (0 rows scanned / cache empty):** `Message` shape (`No enabled locations found to scan today.`) -> connect to `Mail (IMAP)` -> **`Stop`** *(prevents `Retrieve from Cache` from failing on an empty cache!)*.
      - **`True`:** Continue to step 2 below.
   2. **`Retrieve from Cache`** (`CACHE_Scan_Results`):
      - **Retrieve:** **`IDX_RowNum`** (or `All Documents` if available in your Boomi version)
      - **Keys -> `rowNum` -> Parameter Value:** **`Static` = `ALL`** *(make sure "Enforce one index entry per document" is **unchecked** in `CACHE_Scan_Results` so all rows under `ALL` are returned!)*
      - **Fail if no documents:** **Unchecked**
   3. **`Message`** shape (`Build HTML Table Rows`):
      - **Combine documents into a single message:** **CHECKED**
      - **Message:**
        ```html
        <tr style="{4}"><td>{1}</td><td>{2}</td><td>{3}</td></tr>
        ```
      - **Variables (JSON Profile -> `PROF_ScanResult_JSON`):**
        - `{1}` = `processName`
        - `{2}` = `mountLocation`
        - `{3}` = `fileCount`
        - `{4}` = `rowStyle`
   3. **`Message`** shape (`Wrap Full HTML Email`):
      - **Combine documents into a single message:** **Unchecked**
      - **Message:**
        ```html
        <html>
        <body style="font-family: Arial, sans-serif; font-size: 13px; color: #222;">
          <h3>Daily File Count Monitoring Report</h3>
          <table border="1" cellpadding="6" cellspacing="0" style="border-collapse: collapse; width: 100%;">
            <tr style="background-color: #2c3e50; color: #ffffff; text-align: left;">
              <th>Process Name</th>
              <th>Mount Location</th>
              <th>File Count</th>
            </tr>
            {1}
          </table>
        </body>
        </html>
        ```
      - **Variable `{1}`:** `Current Data`
   4. **`Mail (IMAP)`** (`Send Monitoring Email`) -> **`Stop`**.
