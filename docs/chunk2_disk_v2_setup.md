# Chunk 2: Scan 1 Disk Directory (Read-Only)

**Goal:** Connect Boomi to one real directory on your DEV Linux server using **`Disk v2` (`LIST`)**, count only the files (without downloading contents or deleting anything), and email yourself the real count.

---

## Why `Disk v2 (LIST)` Instead of `Disk (GET)`?
- **`Disk (GET)`** downloads the entire content of every file into Atom memory (dangerous on large files) and can delete files if configured wrong.
- **`Disk v2 (LIST)`** only asks the OS for **file metadata** (name, size, modified date)—100% read-only and zero file bytes loaded.

## Handling the "0 Files" Edge Case (Important Boomi Concept!)
When a folder is **empty**, `Disk v2 (LIST)` outputs **0 documents**, which means any shape placed right after it **will not execute**.
To guarantee we still report `Count = 0` instead of silently skipping empty folders, we use a **2-Branch pattern**:
1. **Before Branch:** Initialize `DPP_FILE_COUNT = 0`.
2. **Branch 1:** Run `Disk v2 (LIST)` -> Groovy counter script (updates `DPP_FILE_COUNT` if files exist; if 0 files, Branch 1 does nothing and `DPP_FILE_COUNT` stays `0`).
3. **Branch 2:** Always runs after Branch 1 finishes -> reads `DPP_FILE_COUNT` and sends the email!

---

## Step 2.1: Create the `Disk v2` Connection & `LIST` Operation

1. **Connection:**
   - Inside `File_Count_Monitoring/Connections`, create a **Connection** named `CONN_Disk_Monitor`.
   - **Connector Type:** **`Disk v2`**
   - **Directory:** Enter a real readable directory on your DEV Linux server (e.g. `/tmp` or one of your actual inbound directories).
   - **Save and Close**.

2. **Operation:**
   - Inside `File_Count_Monitoring/Operations`, create an **Operation** named `OP_Disk_v2_List`.
   - **Connector Type:** **`Disk v2`**
   - **Connector Action:** **`LIST`**
   - Click **Import** (top right of the Operation) -> choose your **DEV Atom** -> complete the import wizard so Boomi generates the response profile.
   - Check these **Options** carefully:
     - **File Matching Type:** `Wildcards`
     - **File Filter** (or **File Name Filter**): `*`
     - **Include Subdirectories / Recursive:** **Unchecked** *(counts only the target folder)*
     - **Max Files / Maximum Number of Files:** Check if there is a limit field (e.g., set to `0` or a high number if `0` means unlimited—check the field tooltip in Boomi UI so large folders aren't truncated at 100).
   - **Save and Close**.

---

## Step 2.2: Update `PROC_Daily_File_Count_Monitor` for Chunk 2

We will modify `PROC_Daily_File_Count_Monitor` to run the scan in **Branch 1** and send the email in **Branch 2**:

1. **Initialize Properties (`Set Properties` shape right after `Start`):**
   - Drag a **`Set Properties`** shape after `Start` (Name: `Init Test Scan`).
   - Add 4 `Dynamic Process Property` rows:
     - `DPP_TEST_LOCATION` = Static: `DEV Disk Test`
     - `DPP_TEST_DIR` = Static: `<same directory path you put in CONN_Disk_Monitor>`
     - `DPP_TEST_FILTER` = Static: `*`
     - `DPP_FILE_COUNT` = Static: `0`

2. **Add a `Branch` Shape:**
   - Drag a **`Branch`** shape after `Init Test Scan` -> set **Number of Branches** to **`2`**.

3. **Build Branch 1 (Scan & Count):**
   - Drag a **`Connector`** shape onto Branch 1:
     - **Display Name:** `List Disk Files`
     - **Connector:** `Disk v2`
     - **Action:** `LIST`
     - **Connection:** `CONN_Disk_Monitor`
     - **Operation:** `OP_Disk_v2_List`
     - *(Optional for Chunk 2, needed in Chunk 4)*: Under **`Dynamic Operation Properties`**, check if **`Directory`** and **`File Filter`** (or `File Name`) are available inputs—if you map `Directory` -> `DPP_TEST_DIR`, you can override the Connection's directory dynamically!
   - Drag a **`Data Process`** shape after `List Disk Files`:
     - **Display Name:** `Count Listed Files`
     - Click **`+`** under Processing Steps -> **Processing Step:** `Custom Scripting` -> **Language:** `Groovy 2.4`.
     - Click **Edit Script** and paste [`../scripts/count_listed_files.groovy`](../scripts/count_listed_files.groovy).
     - Click **OK**.
   - Connect `Count Listed Files` -> **`Stop`** shape.

4. **Build Branch 2 (Send Email with Real Count):**
   - Move your existing Chunk 1 shapes (`Message`, `Set Properties`, `Send Monitoring Email`, `Stop`) onto **Branch 2**!
   - Open your **`Message`** shape (`Sample HTML Email`):
     - Under **Variables**, click **`+`** to add 3 variables:
       - `{1}` -> `Process Property` -> `Dynamic Process Property`: `DPP_TEST_LOCATION`
       - `{2}` -> `Process Property` -> `Dynamic Process Property`: `DPP_TEST_DIR`
       - `{3}` -> `Process Property` -> `Dynamic Process Property`: `DPP_FILE_COUNT`
     - Update the sample table row in the HTML to use `{1}`, `{2}`, `{3}`:
       ```html
       <tr>
         <td>{1}</td>
         <td>{2}</td>
         <td>{3}</td>
         <td>50</td>
         <td style="color: green; font-weight: bold;">OK</td>
       </tr>
       ```
       *(Reminder: In Boomi `Message` shapes, `{1}`, `{2}`, `{3}` substitute the variables you added below the text box!)*

---

## Step 2.3: Test & Verify Against Linux `ls`
1. **Save** the process and click **Test** on your **DEV Atom**.
2. Check your inbox: you should receive the email showing the **real file count** for that directory!
3. Cross-check on your Linux server (via SSH with your `adm` account) that the count matches `ls -1p <directory> | grep -v / | wc -l` (files only, excluding subdirectories).
4. **Bonus check in Boomi Test View:** Click the **`List Disk Files`** shape in the Test execution canvas -> open **Shape Source Data** (output documents) and note the exact JSON field names returned by `Disk v2` (so we confirm whether it uses `fileName`, `isDirectory`, etc.).
