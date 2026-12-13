# Chunk 1: Workspace Setup & HTML Email Test (`Mail (IMAP)`)

**Goal:** Build your first test process on the DEV Atom and receive a formatted HTML email in your inbox.

---

## Step 1.1: Inspect Your Existing `Mail (IMAP)` Connection
Before creating anything new, inspect your working `Mail (IMAP)` Connection in **Integration -> Build**:
1. Open an existing process that sends mail and click its **`Mail (IMAP)` Connection** (do **not** edit it).
2. You can **reuse this existing Connection** directly in your new process! Just check whether the **Outbound (SMTP)** section uses a service account (and note whether your SMTP server lets you set `From` to your own email, or requires `From` to match the authenticated Outbound User Name).

### Understanding `Mail (IMAP)` Connection Fields
| Section | Field | Purpose |
| :--- | :--- | :--- |
| **Outbound (Sending)** | **Outbound Host** | SMTP server hostname/IP |
| | **Outbound Port** | `25` (internal relay), `587` (TLS), or `465` (SSL) |
| | **Outbound Authentication Type** | `None`, `Basic`, or `OAuth 2.0` |
| | **Outbound User Name / Password** | SMTP credentials (if `Basic`) |
| | **Outbound Use TLS / SSL** | Encryption setting matching your port |
| **Inbound (Reading)** | **Inbound Host / Port / Auth / etc.** | **Ignore / leave blank** (only needed for reading an inbox) |

---

## Step 1.2: Create Folder Structure
In **Component Explorer**:
1. Create root folder: `File_Count_Monitoring`
2. Inside it, create 4 subfolders:
   - `Processes`
   - `Connections`
   - `Operations`
   - `Scripts`

---

## Step 1.3: Create the Main Process
1. In `File_Count_Monitoring/Processes`, create a **Process** named `PROC_Daily_File_Count_Monitor`.
2. Choose **`No Data`** as the **Start** shape.
   - *Why `No Data`?* Scheduled/batch processes don't start with an incoming payload; `No Data` sends 1 empty kickoff document to start the flow.

---

## Step 1.4: Add `Message` Shape (Sample HTML Body)
1. Drag a **`Message`** shape to the right of `Start`.
2. **Display Name:** `Sample HTML Email`
3. Leave **"Combine documents into a single message"** unchecked.
4. Paste the contents of [`../templates/chunk1_test_email.html`](../templates/chunk1_test_email.html) into the **Message** box and click **OK**.

---

## Step 1.5: Add `Set Properties` Shape (Mail Properties)
1. Drag a **`Set Properties`** shape to the right of `Sample HTML Email`.
2. **Important UI rule for `Set Properties`:**
   - **Left panel (`Properties to Set`):** Each row is a *separate* target variable.
   - **Right panel (`Parameters`):** Multiple values added here for ONE selected property get **concatenated (joined together)** in top-to-bottom order—Boomi does not pick just one.
   - If the same property name is added twice on the left, the **last (bottom)** one wins.
3. Add **3 separate rows** on the **left** (`Properties to Set`), each with **1 `Static` parameter** on the right:
   - `Dynamic Process Property` -> `DPP_MAIL_FROM` -> Static: `<your.email@company.com>` *(or the SMTP service account if required by your server)*
   - `Dynamic Process Property` -> `DPP_MAIL_TO` -> Static: `<your.email@company.com>`
   - `Dynamic Process Property` -> `DPP_MAIL_SUBJECT` -> Static: `[TEST] Daily File Count Monitor - Chunk 1`
4. Click **OK**.

---

## Step 1.6: Add & Configure `Mail (IMAP)` Connector Shape
1. Drag a **`Connector`** shape to the right of `Set Properties`.
2. **Display Name:** `Send Monitoring Email`
3. **Connector:** `Mail (IMAP)`
4. **Action:** `SEND`
5. **Connection:** Select your **existing** `Mail (IMAP)` Connection.
6. **Operation:** Click **`+`** to create `OP_Mail_IMAP_Send_HTML` inside `File_Count_Monitoring/Operations`:
   - Leave **From / To / Subject** blank (or set defaults), since we pass them dynamically.
   - Set **Body Content Type** (or **Content Type**) to **`text/html`**.
   - **Save and Close** the Operation.
7. Still in the `Mail (IMAP)` Connector dialog, open the **`Dynamic Operation Properties`** tab and click **`+`** 3 times:

   | Input (Operation Field) | Type | Property Name |
   | :--- | :--- | :--- |
   | **From** | `Process Property` -> `Dynamic Process Property` | `DPP_MAIL_FROM` |
   | **To** | `Process Property` -> `Dynamic Process Property` | `DPP_MAIL_TO` |
   | **Subject** | `Process Property` -> `Dynamic Process Property` | `DPP_MAIL_SUBJECT` |

   *(Note: If your existing process instead uses `Set Properties -> Document Property -> Connectors -> Mail (IMAP) -> To / From / Subject`, that also works—just use one approach or the other consistently.)*
8. Click **OK**.

---

## Step 1.7: Connect & Test
1. Connect: `Start` -> `Sample HTML Email` -> `Set Properties` -> `Send Monitoring Email` -> `Stop` shape.
2. **Save** the process.
3. Click **Test** -> select your **DEV Atom** -> **Run Test**.
4. **Expected Result:** All shapes turn green and you receive the formatted HTML table email in your inbox.
