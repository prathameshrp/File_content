# Final JSch Architecture (QA-Only Runtime -> PROD + SFTP Scanning)

Because **`com.jcraft.jsch.JSch`** is already installed on your Boomi runtime (proven by your existing `df -hi` process), this design runs **from QA only** and scans all PROD Linux servers and SFTP endpoints cleanly in **4 shapes**.

---

## Why This Beats the 15-Branch `Route` + Connectors Setup
- **4 shapes total:** `Start -> Set Properties -> Data Process #1 (JSch Collector) -> Data Process #2 (HTML Builder) -> Mail (IMAP) -> Stop`.
- **1 login per server:** Groups all locations sharing the same `serverKey` into **one single SSH/SFTP session**.
- **Zero file downloads:** Uses `find ... | wc -l` over SSH (`mode: "SSH"`) and metadata-only `ChannelSftp.ls()` over SFTP (`mode: "SFTP"`).
- **Automatic deduplication:** Identical `(serverKey + directory + filter)` entries are scanned once and reused.
- **Full filter support:** `*.zip`, `*/*.pdf` (1 subdir deep), `{sub1,sub2}/*.pdf`, `DOC*/*.zip`, `**/*.pdf` (recursive).
- **Real error safety:** SSH checks `[ -d dir ]` and `[ -r dir ]` before `find` so missing/unreadable folders report `ERROR` instead of a fake `0`.

---

## Boomi Process Setup (5 Minutes)

1. **`Process Property` Component (`PP_FileCount_Config`):**
   - Store your server usernames, passwords (type: **Password**, **Extensible**), `Mail_From`, `Mail_To`, and `Mail_Subject_Prefix`.
   - *(Never hardcode passwords inside Groovy scripts or GitHub!)*

2. **`Start`** (`No Data`) -> **`Set Properties`:**
   - `DPP_START_TIME_STR` = `Date/Time` -> `Current Date` -> `yyyy-MM-dd HH:mm:ss.SSS`
   - `DPP_Username_Linux`, `DPP_Password_PROD`, `DPP_Password_QA`, `DPP_Username_MFT`, `DPP_Password_MFT` <- mapped from `PP_FileCount_Config`
   - `DPP_MAIL_FROM`, `DPP_MAIL_TO` <- mapped from `PP_FileCount_Config`
   - `DPP_MAIL_SUBJECT` = `PP_FileCount_Config -> Mail_Subject_Prefix` + `Date/Time -> Current Date (dd-MMM-yyyy)`

3. **`Data Process` #1 (`Collect File Counts`):**
   - Step: `Custom Scripting` (**`Groovy 2.4`**) -> paste [`../scripts/jsch_collect_file_counts.groovy`](../scripts/jsch_collect_file_counts.groovy).
   - Update the `servers` and `targets` maps inside Boomi with your real hostnames and paths.

4. **`Data Process` #2 (`Build HTML Email`):**
   - Step: `Custom Scripting` (**`Groovy 2.4`**) -> paste [`../scripts/jsch_build_html_report.groovy`](../scripts/jsch_build_html_report.groovy).

5. **`Mail (IMAP)`** (`SEND`, `OP_Mail_IMAP_Send_HTML` with `Body Content Type = text/html`, `Dynamic Operation Properties` for `From`, `To`, `Subject`) -> **`Stop`**.
