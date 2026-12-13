# Chunk 4 (Refactored): Cross Reference Table + Reusing Legacy `SFTP` Connections

**Why this refactor?**
1. Managing 20–30 locations in a **Boomi Cross Reference Table (CRT)** gives you an Excel-like table (with CSV import/export and Environment Extensions support)—much cleaner than editing raw JSON inside a `Message` shape.
2. You can **reuse your existing legacy `SFTP` Connections** directly (without recreating passwords or converting everything to `SFTP v2`).

---

## 1. Why You Saw `"Unknown ConnectionKey: DISK"` Earlier
The `Route` shape checks `DPP_CONN_KEY` using **exact, case-sensitive** matching. When a `connectionKey` (`DISK`, `SFTP_MQFTP_mqm`) didn't match any Route Value on the `Route` shape, it fell into `Default` -> `Exception` -> `Try/Catch` caught it as `ERROR` (which also proved your `Try/Catch` safety net works!).
Make sure every `ConnectionKey` value in your table has an exact matching Route Value on the `Route` shape.

---

## 2. Create Cross Reference Table: `CRT_Monitored_Locations`

1. Inside `File_Count_Monitoring` (or a `Config` subfolder), create a **Cross Reference Table** named `CRT_Monitored_Locations`.
2. Add **8 columns**:
   - `RowNum`
   - `LocationName`
   - `Type` *(use `DISK` or `SFTP_LEGACY` or `SFTP_V2`)*
   - `ConnectionKey` *(e.g. `DISK`, `SFTP_MQFTP_mqm`, etc.)*
   - `Directory`
   - `Filter` *(use `*` for all files, or e.g. `*.csv`)*
   - `Threshold` *(integer, or leave blank to use `DPP_DEFAULT_THRESHOLD`)*
   - `Enabled` *(`true` or `false`)*
3. You can import [`../config/crt_monitored_locations_example.csv`](../config/crt_monitored_locations_example.csv) directly using the **Import CSV** button (or add rows manually).
4. **CRITICAL CRT RULE (`RowNum`):**
   - `RowNum` must stay contiguous (`1, 2, 3, 4, ...`).
   - To temporarily disable or "remove" a middle row **without renumbering**, simply change its `Enabled` column to `false`!

---

## 3. Update `Pr_B469_FileCount_Process` (CRT Lookup Loop)

Replace the `Message` + `Split` + `Flow Control` on Branch 1 with a clean **CRT Loop**:

1. **`Start`** (`No Data`) -> **`Set Properties`** (`Init Globals`):
   - `DPP_ROW_NUM` = Static: `1`
   - `DPP_DEFAULT_THRESHOLD` = Static: `100`
   - `DPP_ALL_RESULTS_JSON` = Static: `[]`
   - `DPP_MAIL_FROM` / `DPP_MAIL_TO` / `DPP_MAIL_SUBJECT`

2. **`Branch`** (`Number of Branches`: `2`):
   - **Branch 1 (Scan All CRT Rows):**
     1. **`Set Properties`** (`Lookup CRT Row`):
        Add 7 `Dynamic Process Property` rows, each using Parameter Type = **`Cross Reference Lookup`** (Table: `CRT_Monitored_Locations`, Input Match: `RowNum` = `Dynamic Process Property: DPP_ROW_NUM`):
        - `DPP_LOC_NAME` <- Output Column: `LocationName`
        - `DPP_LOC_TYPE` <- Output Column: `Type`
        - `DPP_CONN_KEY` <- Output Column: `ConnectionKey`
        - `DPP_DIR` <- Output Column: `Directory`
        - `DPP_FILTER` <- Output Column: `Filter`
        - `DPP_THRESHOLD` <- Output Column: `Threshold`
        - `DPP_ENABLED` <- Output Column: `Enabled`
     2. **`Decision`** (`More CRT Rows?`):
        - First Value: `Process Property -> Dynamic Process Property -> DPP_LOC_NAME`
        - Comparison: **`Not Equal To`**
        - Second Value: `Static` *(leave empty!)*
        - **`False` path (End of CRT!)** -> connect to **`Stop`**. *(Branch 2 will now run!)*
        - **`True` path (Row found!)** -> connect to a 2nd **`Decision`** (`Is Enabled?`):
          - First Value: `Process Property -> Dynamic Process Property -> DPP_ENABLED`
          - Comparison: **`Not Equal To`**
          - Second Value: `Static` = `false`
          - **`True` path (Enabled)** -> **`Process Call`** (`Pr_Sub_B469`, Wait = **Checked**, Abort if fails = **Unchecked**) -> connect to `Increment Row Num` (below).
          - **`False` path (Disabled)** -> connect directly to `Increment Row Num` (below).
     3. **`Data Process`** (`Increment Row Num`, Language: **`Groovy 2.4`**):
        - Paste [`../scripts/increment_row_num.groovy`](../scripts/increment_row_num.groovy).
        - **Drag the output arrow from `Increment Row Num` BACK to `Lookup CRT Row`!**
   - **Branch 2 (Runs after loop finishes):**
     - `Message` (`<pre>{1}</pre>` where `{1}` = `DPP_ALL_RESULTS_JSON`) -> `Mail (IMAP)` -> `Stop`.

---

## 4. Update `Pr_Sub_B469` (Reuse Existing Legacy `SFTP` Connections)

1. Replace `Parse Location Config` with **`Data Process`** (`Init CRT Scan Props`, Language: **`Groovy 2.4`**) using [`../scripts/init_crt_scan_props.groovy`](../scripts/init_crt_scan_props.groovy).
2. Inside `Try/Catch` -> `Route` (`DPP_CONN_KEY`):
   - **Route Value `DISK`:**
     - `Data Process` (`Scan Disk Directory` using `scan_disk_directory.groovy`, **`Groovy 2.4`**) -> `Stop`.
   - **Each Legacy SFTP Route Value (e.g., `SFTP_MQFTP_mqm`):**
     1. **`Set Properties`** (`Set Legacy SFTP Props`):
        - `Document Property` -> `Connectors` -> **`SFTP`** -> **`Remote Directory`** = `Dynamic Process Property: DPP_DIR`
        - `Document Property` -> `Connectors` -> **`SFTP`** -> **`File Filter`** = `Dynamic Process Property: DPP_FILTER`
     2. **`SFTP` Connector** (`Action: GET`):
        - **Connection:** Select your **existing legacy `SFTP` Connection**!
        - **Operation:** Create **1 shared Operation** `OP_SFTP_Legacy_Get_Count` (`Connector Action: Get`):
          - **SFTP Action:** **`Get`** *(CRITICAL: NEVER pick `Get and Delete`!!)*
          - **File Filter:** `*` *(overridden by `Set Properties` above)*
          - **File Matching Type:** `Wildcards`
          - **Maximum Files to Read:** `0` *(check tooltip: `0` = all files)*
     3. **`Data Process`** (`Count Listed Files`, **`Groovy 2.4`**) using updated [`../scripts/count_listed_files.groovy`](../scripts/count_listed_files.groovy) -> `Stop`.

> **Important Trade-off to Know for Legacy `SFTP (Get)`:**
> Unlike `SFTP v2 (QUERY)` (metadata only), legacy `SFTP (Get)` downloads the file bodies into the Atom to return them (though it leaves them untouched on the server as long as Action = `Get`). This is completely fine for small/normal files, but if any monitored SFTP folder contains **multi-GB files**, use `SFTP v2 (QUERY)` for that specific server instead.
