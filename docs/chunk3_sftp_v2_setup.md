# Chunk 3: Scan 1 SFTP Directory (Read-Only)

**Goal:** Connect to one SFTP server using **`SFTP v2` (`QUERY`)**, count files in a remote directory (without downloading file contents or deleting files), and email yourself the real count.

---

## Why `SFTP v2 (QUERY)` Instead of `SFTP (GET)`?
- **`SFTP (GET)`** downloads the entire file payload into Atom memory.
- **`SFTP v2 (QUERY)`** queries only **file metadata** (filename, size, modified date, directory flag)—100% read-only and safe on large folders.

> **Tip on Existing Connections:** Just like `Mail (IMAP)`, if your Boomi tenant already has working **`SFTP v2`** Connection components for your servers, you can **reuse** one of them here (or create a new `SFTP v2` Connection in `File_Count_Monitoring/Connections`).

---

## Step 3.1: Create (or Pick) an `SFTP v2` Connection

If creating a new one inside `File_Count_Monitoring/Connections`:
1. Create a **Connection** named `CONN_SFTP_Test`.
2. **Connector Type:** **`SFTP v2`**
3. Fill in:
   - **Host:** SFTP server hostname or IP
   - **Port:** `22`
   - **Authentication Type:** `Username and Password`
   - **User Name / Password:** Your SFTP credentials
   - **Remote Directory:** Enter a base directory (e.g. `/` or `/inbound` — or your target folder for this Chunk 3 test)
4. **Save and Close**.

---

## Step 3.2: Create the `SFTP v2 (QUERY)` Operation

1. Inside `File_Count_Monitoring/Operations`, create an **Operation** named `OP_SFTP_v2_Query`.
2. **Connector Type:** **`SFTP v2`**
3. **Connector Action:** **`QUERY`**
4. Click **Import** (top right) -> select your **DEV Atom** and your `SFTP v2` Connection -> select the Object Type shown (e.g., **`File`** / metadata object) -> finish the wizard.
5. Check the **Options** and **Filters** tabs in the Operation:
   - **File Matching / Filter / Max Rows:** Note if there is a **Max Results** / **Include Subdirectories** setting (make sure subdirectories are excluded unless wanted, and check any row cap).
   - **Filters tab (important for Chunk 4!):** Look at the **Filters** tab at the bottom of the `QUERY` Operation. Notice what filterable fields appear (for example `fileName`, `remoteDirectory`, etc.).
     - For Chunk 3's first test, you can leave Filters empty (to list the Connection's Remote Directory) OR add a filter if required by your `SFTP v2` Import wizard.

---

## Step 3.3: Test `SFTP v2 (QUERY)` in `PROC_Daily_File_Count_Monitor`

To keep Chunk 2 intact while testing Chunk 3:
1. In `Init Test Scan` (`Set Properties`), update `DPP_TEST_LOCATION` = `DEV SFTP Test` and `DPP_TEST_DIR` = `<remote folder path>`.
2. In **Branch 1**, temporarily disconnect `List Disk Files` (keep it off to the side on the canvas so we reuse it in Chunk 4!) and connect **`SFTP v2` Connector** in its place:
   - **Display Name:** `Query SFTP Files`
   - **Connector:** `SFTP v2`
   - **Action:** `QUERY`
   - **Connection:** Your `SFTP v2` Connection
   - **Operation:** `OP_SFTP_v2_Query`
   - Connect `Query SFTP Files` -> `Count Listed Files` (`Data Process` running [`count_listed_files.groovy`](../scripts/count_listed_files.groovy)) -> `Stop`.
3. **Save** and click **Test** on your **DEV Atom**.

---

## Step 3.4: Verify & Inspect Two Things for Chunk 4
1. Check your inbox: confirm the email shows the **real file count** from that SFTP directory (compare against your SFTP client / `ls`).
2. In Boomi **Test View**, click **`Query SFTP Files` -> Shape Source Data** and note:
   - What JSON fields `SFTP v2 (QUERY)` outputs (e.g., `fileName`, `isDirectory`, etc.).
   - Whether **`Query SFTP Files`** has **`Parameters`** (from Operation Filters) or **`Dynamic Operation Properties`** or **`Document Property -> Connectors -> SFTP v2`** to pass `Remote Directory` and `File Filter` dynamically!
   - Also check `Set Properties -> Document Property -> Connectors -> Disk v2` to see if `Disk v2` exposes `Directory` / `File Filter` there (since `Dynamic Operation Properties` didn't show it on `Disk v2`).
