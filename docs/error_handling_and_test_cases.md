# Process Property Credentials, Error Handling & Test Cases

This guide covers your senior reviewer's feedback:
1. **Storing credentials & config cleanly in a `Process Property` component (`PP_FileCount_Config`).**
2. **Proper Boomi error handling in BOTH the Main Process and Subprocess (or JSch collector).**
3. **Executable error-handling test cases to verify every failure path.**

---

## 1. Store Credentials & Config in a Defined `Process Property` Component

1. Create a **Process Property** component named `PP_FileCount_Config` inside `File_Count_Monitoring/Config`.
2. Add these properties and mark **Extensible** on all of them (and **Type = Password** on every password field so Boomi masks/encrypts them!):
   - `Username_Linux` (String)
   - `Password_PROD` (**Password**)
   - `Password_QA` (**Password**)
   - `Username_MFT` (String)
   - `Password_MFT` (**Password**)
   - `Mail_From` (String)
   - `Mail_To` (String)
   - `Mail_Subject_Prefix` (String, default: `Daily File Count Monitoring Report - `)
   - `Alert_Error_To` (String — fallback recipient if the main Mail/process crashes)
3. In **`Start` -> `Set Properties` (`Init Globals & Creds`)**:
   - Map `PP_FileCount_Config` values into `DPP_Username_Linux`, `DPP_Password_PROD`, `DPP_Password_QA`, `DPP_Username_MFT`, `DPP_Password_MFT`, `DPP_MAIL_FROM`, `DPP_MAIL_TO`, and `DPP_MAIL_SUBJECT`.
4. In **Process -> Extensions** (and **Manage -> Atom Management -> Environment Extensions**), set environment-specific values for DEV, QA, and PROD.

---

## 2. Senior-Grade Error Handling (Main Process + Subprocess)

### A. Main Process (`B469_Daily_FileCount_Monitoring_Report`)
Never leave the Main Process unprotected—if `Mail (IMAP)`, `CRT Lookup`, or a script throws an unhandled error, Process Reporting must catch, log, and fail visibly.

```mermaid
flowchart TD
    Start["Start (No Data)"] --> OuterTry["Outer Try/Catch (All Errors, Retry = 0)"]
    OuterTry -->|Try| Body["Init Config -> Scan (JSch or CRT+Subprocess) -> Build HTML -> Mail (IMAP) -> Stop"]
    OuterTry -->|Catch| NotifyErr["Notify Shape (Level: ERROR, Include Execution Id & Try/Catch Message)"]
    NotifyErr --> AlertMail["Optional: Send Fallback Alert Email (Alert_Error_To)"]
    AlertMail --> ReThrow["Exception Shape (Re-throw Fatal Error so Process Reporting Marks Execution FAILED)"]
```

**5 Rules Seniors Check on the Main Process:**
1. **Outer `Try/Catch` wraps the entire process** (`Failure Trigger: All Errors`, `Retry: 0`).
2. **`Mail (IMAP)` Operation:** Ensure **Return Application Error Responses** is **UNCHECKED** so SMTP/auth failures jump to `Catch`.
3. **If using `Process Call` to a Subprocess:**
   - Set **Wait for process to complete = CHECKED**.
   - Set **Abort if process fails = UNCHECKED** *(so an unexpected child failure in Row 3 doesn't silently skip Rows 4–25 without hitting Branch 2—OR if a fatal error is thrown, outer `Try/Catch` handles it)*.
4. **`Notify` Shape in `Catch`:** Always log **`Level: Error`** with `Execution Id`, `Process Name`, and `Document Property -> Meta Data -> Try/Catch Message` so errors are searchable in Process Reporting.
5. **Re-throw via `Exception` Shape in Outer `Catch`:** Do **not** swallow a fatal failure with `Stop`! Ending outer `Catch` with an **`Exception`** shape marks the run **Red (Failed)** in Process Reporting and triggers AtomSphere error email notifications.

### B. Subprocess (`B469_SUB_Daily_FileCount_Monitoring_Scan`) / JSch Collector
Individual directory/server errors should **not** abort the whole daily report—they must be isolated, logged, and surfaced in the email table:

1. **Per-Location `Try/Catch` (`Retry: 0` or `1` for transient network glitches):**
   - `Try` -> `Set Properties` -> `Route` -> Connector / Script.
   - `Default` on `Route` **must** connect to an **`Exception`** shape (`Unknown ConnectionKey: {1}`), never to `Stop`.
   - `Catch` -> **`Notify` (`Level: Warning` or `Error`, logging `DPP_PROCESS_NAME`, `DPP_DIR`, and `Try/Catch Message`)** -> `Set Properties` (`DPP_STATUS = ERROR`, `DPP_ERROR_MSG = Try/Catch Message`, `DPP_ERROR_ENCOUNTERED = true`) -> Branch 2 returns the `ERROR` row cleanly!
2. **In [`jsch_collect_file_counts.groovy`](../scripts/jsch_collect_file_counts.groovy) + [`jsch_build_html_report.groovy`](../scripts/jsch_build_html_report.groovy):**
   - Explicitly validates missing credentials (`Missing credentials in Process Property`) and empty `directory` paths.
   - Checks `[ -d dir ]` and `[ -r dir ]` over SSH before running `find` so missing/unreadable paths report `ERROR` instead of a misleading `0`.
   - Sets `DPP_ERROR_ENCOUNTERED` (`true`/`false`), `DPP_ERROR_MESSAGES`, `DPP_WARNING_COUNT`, `DPP_ERROR_COUNT`.
   - Tags email subject automatically (`[OK]`, `[WARNING - N Exceeded]`, `[ERROR - N Failed]`) and adds an **Attention Banner** above the table when any error or warning occurs.

---

## 3. Error-Handling Test Cases (Run & Verify Every Case)

| Test ID | Scenario | How to Trigger in Test / DEV / QA | Expected Result |
| :--- | :--- | :--- | :--- |
| **TC-01** | **Non-existent directory** | Set 1 row's `Directory` to `/mnt/does/not/exist/test` while keeping other rows valid. | That row shows `ERROR: Directory does not exist` in a **soft red cell**; all other rows still show real counts; `DPP_ERROR_ENCOUNTERED = true`; subject tagged `[ERROR - 1 Failed]`; Process Log shows `SEVERE` entry. |
| **TC-02** | **Permission denied** | Point 1 row to a directory with `chmod 000` (or root-only folder like `/root`). | That row shows `ERROR: Read permission denied` (soft red cell); other rows succeed normally. |
| **TC-03** | **Wrong password / Auth failure** | Temporarily set a wrong password in `PP_FileCount_Config` (Test/QA Extension) for 1 server while another server has valid credentials. | All targets on that bad-auth server show `ERROR: Connection failed (...): Auth fail`; targets on other healthy servers still succeed and appear in the email. |
| **TC-04** | **Unreachable host / Timeout** | Add a target with a non-routable IP (e.g. `192.0.2.1`) or wrong SSH port. | Connection times out cleanly (~15s), marks only that server's rows as `ERROR: Connection failed`, and sends the email with remaining servers' counts. |
| **TC-05** | **Unknown `serverKey` / `ConnectionKey`** | Put `UNKNOWN_SERVER_KEY` on 1 test row in CRT / `targets`. | Caught cleanly (`ERROR: Unknown serverKey / ConnectionKey`), does **not** crash the process or return a misleading `0`. |
| **TC-06** | **Missing/Blank Credentials in Process Property** | Leave `Password_QA` blank in `PP_FileCount_Config` for a QA target. | Fails fast with `ERROR: Missing credentials in Process Property for ...` (no `NullPointerException`, no SSH hang). |
| **TC-07** | **Fatal Main Process failure (Mail / SMTP broken)** | Temporarily set `Mail_To` to an invalid syntax or point `Mail (IMAP)` to a bad host (`Return Application Error Responses = UNCHECKED`). | Outer `Try/Catch` catches it, **`Notify`** logs `ERROR` with Execution ID + Try/Catch Message, and **`Exception`** re-throws so **Process Reporting marks the execution Red (`Failed`)**. |
