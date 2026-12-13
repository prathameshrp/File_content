# Chunk 4: Multi-Location Config, Routing & Aggregation

**Goal:** Scan all configured Disk and SFTP directories from one JSON list, handle per-location errors cleanly (`ERROR` row instead of crashing the whole job), and aggregate every location into one JSON summary array.

---

## Architecture Overview (Why Two Processes?)
We split the work into:
1. **Main Process (`PROC_Daily_File_Count_Monitor`):** Loads the JSON list -> splits into 1 doc per enabled location -> runs them **one at a time** (`Flow Control`) -> calls the subprocess -> sends the aggregated report in Branch 2.
2. **Subprocess (`SUB_Scan_Single_Location`):** Scans **1 location** inside a **`Try/Catch`**, routes by `connectionKey` (`DISK` vs `SFTP_SERVER_1`, `SFTP_SERVER_2`, ...), counts files, calculates `% of threshold` and `OK` / `WARNING` / `ERROR`, and appends the row into `DPP_ALL_RESULTS_JSON`.

> **Why `Flow Control -> Run each document individually` matters:** Without it, Boomi runs multiple documents in a batch simultaneously and their `DPP_*` variables overwrite each other. Running sequentially (1 document at a time) guarantees 100% accurate counts per folder!

---

## Part A: Build Subprocess `SUB_Scan_Single_Location`

1. Inside `File_Count_Monitoring/Processes`, create a new **Process** named `SUB_Scan_Single_Location`.
2. **Start Shape:** Choose **`Data Passthrough`** *(this lets the Main Process pass 1 location JSON doc into it)*.

### Step A.1: Parse Location & Reset Counters
1. Drag a **`Data Process`** shape after `Start` (`Display Name`: `Parse Location Config`).
2. Add Step: `Custom Scripting` (`Groovy 2.4`) -> paste [`../scripts/parse_location_config.groovy`](../scripts/parse_location_config.groovy).
   - *What it sets:* `DPP_LOC_NAME`, `DPP_LOC_TYPE`, `DPP_CONN_KEY`, `DPP_DIR`, `DPP_FILTER`, `DPP_THRESHOLD` (falls back to `DPP_DEFAULT_THRESHOLD` if `threshold` is `null`), and resets `DPP_FILE_COUNT = "0"`, `DPP_STATUS = "OK"`, `DPP_ERROR_MSG = ""`.

### Step A.2: Add `Branch` (2 Branches)
1. Drag a **`Branch`** shape after `Parse Location Config` -> **Number of Branches:** `2`.
   - **Branch 1** scans the directory inside `Try/Catch`.
   - **Branch 2** always runs afterward to append the result row (`OK`, `WARNING`, or `ERROR`).

### Step A.3: Branch 1 — `Try/Catch` + `Route` by `connectionKey`
1. On **Branch 1**, drag a **`Try/Catch`** shape (`Display Name`: `Catch Location Errors`):
   - **Retry Count:** `0` (or `1` if you want 1 automatic retry on transient SFTP timeouts)
   - **Failure Trigger:** `All Errors`
2. On the **`Try`** path, drag a **`Route`** shape (`Display Name`: `Route by Connection Key`):
   - **Route By:** `Process Property` -> `Dynamic Process Property` -> `DPP_CONN_KEY`
   - Add **Route Values** (Start with `DISK` + 1 or 2 `SFTP_SERVER_*` keys for testing; add the remaining SFTP servers once tested!):
     - **`DISK` branch:**
       - Add a **`Data Process`** shape (`Display Name`: `Scan Disk Directory`) -> `Custom Scripting` (`Groovy 2.4`) -> paste [`../scripts/scan_disk_directory.groovy`](../scripts/scan_disk_directory.groovy) -> **`Stop`**.
       - *(Why Groovy NIO here? Since `Disk v2 (LIST)` didn't expose `Directory` in `Dynamic Operation Properties`, this 15-line read-only Java NIO scanner handles any local or mounted NFS path + wildcard filter dynamically without creating 20 separate Disk Connections!)*
     - **Each `SFTP_SERVER_*` branch (e.g., `SFTP_SERVER_1`):**
       - Add **`SFTP v2`** Connector (`Action`: `QUERY`, `Connection`: that server's SFTP Connection, `Operation`: shared `OP_SFTP_v2_Query`) -> **`Data Process`** (`count_listed_files.groovy`) -> **`Stop`**.
       - **CRITICAL CHECK on `OP_SFTP_v2_Query`:**
         1. Make sure **Return Application Error Responses** is **UNCHECKED** in `OP_SFTP_v2_Query`, otherwise connection/folder errors won't jump to our `Catch` block!
         2. **Passing dynamic directory (`DPP_DIR`) to `SFTP v2 (QUERY)`:** Check where your `SFTP v2` version accepts the directory override:
            - Check **Connector Shape -> `Parameters` tab** (if you added a Query Filter like `directory` / `remoteDirectory` in `OP_SFTP_v2_Query` -> **Filters** tab), **OR**
            - Check **Connector Shape -> `Dynamic Operation Properties`** (`Remote Directory`), **OR**
            - Check **`Set Properties` -> `Document Property` -> `Connectors` -> `SFTP v2`** (`Remote Directory`).
            - *(Note: `count_listed_files.groovy` already applies `DPP_FILTER` wildcard matching in Groovy, so you only need to pass the directory to `SFTP v2`!)*
     - **`Default` branch (unknown `connectionKey`):**
       - Drag an **`Exception`** shape (`Title`: `Unknown Connection Key`, `Message`: `Unknown connectionKey: {1}` where `{1}` is `DPP_CONN_KEY`). This cleanly triggers `Catch`!
3. On the **`Catch`** path:
   - Drag a **`Set Properties`** shape (`Display Name`: `Record Error Status`):
     - `Dynamic Process Property` -> `DPP_STATUS` = Static: `ERROR`
     - `Dynamic Process Property` -> `DPP_ERROR_MSG` = `Document Property` -> `Meta Data` -> **`Try/Catch Message`**
   - Connect to **`Stop`**.

### Step A.4: Branch 2 — Aggregate Row
1. On **Branch 2** of `SUB_Scan_Single_Location`, drag a **`Data Process`** shape (`Display Name`: `Append Location Result`):
   - Add Step: `Custom Scripting` (`Groovy 2.4`) -> paste [`../scripts/append_location_result.groovy`](../scripts/append_location_result.groovy).
2. Connect to **`Stop`**.
3. **Save** `SUB_Scan_Single_Location`.

---

## Part B: Update Main Process `PROC_Daily_File_Count_Monitor`

1. Open `PROC_Daily_File_Count_Monitor`.
2. Right after **`Start`** (`No Data`), update **`Set Properties`** (`Init Global Defaults`):
   - `DPP_DEFAULT_THRESHOLD` = Static: `100`
   - `DPP_ALL_RESULTS_JSON` = Static: `[]`
   - `DPP_MAIL_FROM` = Static: `<your.email@company.com>`
   - `DPP_MAIL_TO` = Static: `<your.email@company.com>`
   - `DPP_MAIL_SUBJECT` = Static: `[CHUNK 4 TEST] Aggregated Scan JSON`
3. Connect to a **`Branch`** shape (`Number of Branches`: `2`).
4. **Branch 1 (Scan All Locations):**
   1. **`Message`** shape (`Monitored Locations Config`): paste a test JSON array based on [`../config/locations_example.json`](../config/locations_example.json) (start with 2 Disk paths, 1 SFTP path, and 1 intentionally bad path like `/does/not/exist` to test `ERROR` handling!).
      - *Important:* Remember if you ever paste JSON into a Boomi `Message` shape and have **no Variables**, check that Boomi doesn't treat `{` as a variable placeholder—actually in Boomi `Message` shapes, **only `{1}`, `{2}` (digits matching Variables) or curly braces when Variables exist** can collide; if `Message` complains about `{`, use **no Variables** on this Config shape or wrap `{` as `'{'`—Wait: easiest way to verify is click **Save**! Even cleaner: if Boomi complains about `{` in `Message`, we'll escape or read from file; normally without Variables `{ "key": "val" }` works, or `'{'` if needed.*
   2. **`Data Process`** shape (`Split Enabled Locations`) -> `Custom Scripting` (`Groovy 2.4`) -> paste [`../scripts/split_enabled_locations.groovy`](../scripts/split_enabled_locations.groovy).
   3. **`Flow Control`** shape:
      - **Parallel Processing Type:** `None` (no threads)
      - **Batch / Document Processing:** Check **`Run each document individually`**.
   4. **`Process Call`** shape:
      - **Process:** `SUB_Scan_Single_Location`
      - **Wait for process to complete:** **Checked**
      - **Abort if process fails:** **Unchecked**
   5. **`Stop`** shape.
5. **Branch 2 (Verify Combined Output):**
   1. **`Message`** shape (`Aggregated JSON Payload`):
      - Message text: `<pre>{1}</pre>`
      - Variable `{1}`: `Process Property` -> `Dynamic Process Property` -> `DPP_ALL_RESULTS_JSON`
   2. Connect to your **`Mail (IMAP)`** Connector (`Send Monitoring Email`) -> **`Stop`**.

---

## Step B.1: Test Chunk 4!
1. **Save** both processes and click **Test** on `PROC_Daily_File_Count_Monitor` (DEV Atom).
2. **Expected Result:** Your inbox receives the combined JSON array showing all test locations—including real counts, `% of threshold`, `OK` / `WARNING`, and `ERROR` for your intentional bad path!

---

## How Future Developers Maintain This
- **Add/Remove/Edit a Disk or SFTP Folder (or Threshold / Filter):** Edit 1 JSON block in `Monitored Locations Config` (set `"enabled": false` to pause monitoring without deleting). Zero shape changes needed.
- **Add a New SFTP Server Connection:** Add 1 new Route value in `SUB_Scan_Single_Location` pointing to the new `SFTP v2` Connection (reusing the same `OP_SFTP_v2_Query` Operation and `count_listed_files.groovy`).
