# Fast Bulletproof Rebuild (1 Process, Zero Cache, Zero Maps)

**Use this simplified architecture to eliminate `Document Cache`, `Map`, `JSON Profile`, and `Process Call` issues cleanly.**

---

## Process Flow (`Pr_B469_FileCount_Process` — Everything in ONE Process)

1. **`Start`** (`No Data`)
2. **`Set Properties`** (`Init Globals`):
   - `DPP_ROW_NUM` = Static: `1`
   - `DPP_HTML_ROWS` = Static: *(empty)*
   - `DPP_MAIL_FROM` = Static: `<your.email@company.com>`
   - `DPP_MAIL_TO` = Static: `<your.email@company.com>`
   - `DPP_MAIL_SUBJECT` = Static: `Daily File Count Monitoring Report`
3. **`Branch`** (`Number of Branches`: `2`):

### Branch 1 — CRT Scan Loop
1. **`Set Properties`** (`Clear Row Name` — loop-back target!):
   - `DPP_PROCESS_NAME` = Static: *(empty)*
2. **`Set Properties`** (`Lookup CRT Row` — `Cross Reference Lookup` on `CRT_Monitored_Locations`, Input `RowNum = DPP_ROW_NUM`):
   - `DPP_PROCESS_NAME` <- `ProcessName`
   - `DPP_LOC_TYPE` <- `Type`
   - `DPP_CONN_KEY` <- `ConnectionKey`
   - `DPP_DIR` <- `Directory`
   - `DPP_FILTER` <- `Filter`
   - `DPP_THRESHOLD` <- `Threshold`
   - `DPP_ENABLED` <- `Enabled`
3. **`Decision`** (`More CRT Rows?`): `DPP_PROCESS_NAME` `Not Equal To` Static *(empty)*
   - **`False`** -> **`Stop`** *(Finished all rows! Boomi moves to Branch 2.)*
   - **`True`** -> **`Decision`** (`Is Enabled?`): `DPP_ENABLED` `Not Equal To` Static `false`
     - **`False`** -> connect straight to Step 6 (`Increment Row Num`).
     - **`True`** -> continue to Step 4.
4. **`Set Properties`** (`Reset Scan Defaults`):
   - `DPP_FILE_COUNT` = Static: `0`
   - `DPP_STATUS` = Static: `OK`
   - `DPP_ERROR_MSG` = Static: *(empty)*
5. **`Branch`** (`Number of Branches`: `2`):
   - **Scan Sub-Branch 1 (Inside `Try/Catch`):**
     - **`Try/Catch`** (`All Errors`) -> **`Route`** (`DPP_CONN_KEY`):
       - **`DISK`:** **`Data Process`** ([`../scripts/scan_disk_directory.groovy`](../scripts/scan_disk_directory.groovy)) -> **`Stop`**.  
         *(Do NOT put a `Disk` / `Disk v2` Connector before it—`scan_disk_directory.groovy` scans `DPP_DIR` directly with `DPP_FILTER` and never hits Test Mode's 100-doc cap!)*
       - **Each SFTP key (e.g. `SFTP_MQFTP_mqm`):**
         1. `Set Properties`: `Document Property -> Connectors -> SFTP -> Remote Directory` = `DPP_DIR`, `File Filter` = `DPP_FILTER`
         2. `SFTP` Connector (`Action: GET`, shared `OP_SFTP_Legacy_Get_Count` with SFTP Action = **`Get`**, Max Files = **`0`**)
         3. **`Data Process`** ([`../scripts/count_listed_files.groovy`](../scripts/count_listed_files.groovy)) -> **`Stop`**.
       - **`Default`:** **`Exception`** (`Unknown ConnectionKey: {1}`)
     - **`Catch`:** **`Set Properties`** (`DPP_STATUS` = Static `ERROR`, `DPP_ERROR_MSG` = `Document Property -> Meta Data -> Try/Catch Message`) -> **`Stop`**.
   - **Scan Sub-Branch 2 (Format & Append HTML Row):**
     - **`Data Process`** ([`../scripts/format_and_append_row.groovy`](../scripts/format_and_append_row.groovy)) -> connect to Step 6 (`Increment Row Num`).
6. **`Data Process`** (`Increment Row Num` using [`../scripts/increment_row_num.groovy`](../scripts/increment_row_num.groovy)):
   - **Drag output arrow BACK to Step 1 (`Clear Row Name`)!**

### Branch 2 — Send HTML Email
1. **`Message`** (`Wrap Full HTML Email`):
   - Copy [`../templates/final_report_preview.html`](../templates/final_report_preview.html) and replace the sample `<tr>...</tr>` rows inside `<tbody>...</tbody>` with **`{1}`**.
   - **Variable `{1}`:** `Process Property` -> `Dynamic Process Property` -> `DPP_HTML_ROWS`.
2. **`Mail (IMAP)`** (`SEND`, Operation `Body Content Type` = **`text/html`**) -> **`Stop`**.

---

## Important Testing Rule
- Build -> **Test Mode** truncates/fails if an SFTP folder has >100 files or >10 MB total.
- **Always Package & Deploy to DEV** and trigger via **Manage -> Process Reporting -> Execute Process** for real full scans!
