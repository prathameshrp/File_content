# Boomi Daily File Count Monitoring Report — Implementation Plan

This is our living tracker for building, testing, and deploying the **Daily File Count Monitoring Report (SFTP & Disk)** process in Boomi. Each chunk ends with a concrete, testable result in Boomi before moving to the next.

## Target Process Architecture

```mermaid
flowchart LR
    Start["Schedule / Manual Run"] --> Config["Load Monitored Locations Config"]
    Config --> Split["Split by Location"]
    Split --> Route{"Type: Disk or SFTP?"}
    Route -->|Disk| DiskList["Disk Scan (Read-Only List)"]
    Route -->|SFTP| SftpList["SFTP Scan (Read-Only Query/List)"]
    DiskList --> Count["Count Files & Compare Threshold"]
    SftpList --> Count
    Count --> TryCatch["Handle Per-Location Errors"]
    TryCatch --> Aggregate["Combine All Location Results"]
    Aggregate --> HtmlGen["Generate HTML Table (Groovy)"]
    HtmlGen --> Email["Send HTML Email via Mail Connector"]
```

## Design Decisions Locked In
- **Connectors:** `Disk v2` (`LIST` action) and `SFTP v2` (`QUERY` action) — read-only metadata only, zero file content downloaded, zero risk of deleting files.
- **Config-Driven Locations:** Single JSON config list with `locationName`, `type` (`DISK` / `SFTP`), `connectionKey`, `directory`, `filter` (`*` or e.g. `*.csv`), `threshold` (optional; falls back to global default threshold), and `enabled`.
- **6+ SFTP Connections Pattern:** `Route` by `connectionKey` to each SFTP Connection (sharing one `SFTP v2 QUERY` Operation), then merge back into a single counting/aggregation path so adding a new location is a 1-line JSON edit.
- **Thresholds & Metrics:** Reports `File Count`, `Threshold`, `% of Threshold`, and `Status` (`OK`, `WARNING` when `count > threshold`, or `ERROR` if a server/path is unreachable).
- **Email Behavior:** Always sends daily (even when all are `OK`), with summary status in the subject line.

---

## Chunk-by-Chunk Roadmap

### Chunk 1: Workspace Setup & Email Sanity Check (COMPLETED)
- **Goal:** Verify you can build, test, and send an HTML email from your DEV Atom.
- **Boomi Components:** Folder structure, Process (`PROC_Daily_File_Count_Monitor`), `Message` shape (sample HTML), `Set Properties`, `Mail (IMAP)` Connection & Operation (`SEND`).
- **Visible Result:** You click **Test** in Boomi Build and receive a formatted HTML test email in your inbox.

### Chunk 2: Scan 1 Disk Directory (Read-Only) (COMPLETED)
- **Goal:** Count files in a single Linux directory without downloading file contents or deleting files.
- **Boomi Components:** `Disk v2` (`LIST`), `Set Properties` / `Data Process` to capture file count.
- **Visible Result:** Process runs on DEV Atom and logs (or emails) the exact file count for 1 real directory.

### Chunk 3: Scan 1 SFTP Directory (Read-Only) (COMPLETED)
- **Goal:** Connect to 1 SFTP server with username/password and count files without downloading payloads or deleting files.
- **Boomi Components:** `SFTP v2` (`QUERY`) Connection & Operation, dynamic directory & filter properties.
- **Visible Result:** Process runs and outputs the real file count from 1 SFTP directory.

### Chunk 4: Multi-Location Config, Routing & Aggregation (CURRENT)
- **Goal:** Scan all configured Disk and SFTP directories from a single maintainable list, with error handling so one unreachable server does not abort the whole report.
- **Boomi Components:** Config JSON (`Message` shape), `Data Process` (Split), `Flow Control` (Run each document individually), `Process Call` subprocess (`Route` + `Try/Catch`), and aggregation into a single JSON array.
- **Visible Result:** Test run scans multiple Disk + SFTP paths and produces one combined JSON summary containing `locationName`, `path`, `fileCount`, `threshold`, `percentOfThreshold`, and `status` (`OK` / `WARNING` / `ERROR`).

### Chunk 5: HTML Report Generation & Threshold Highlighting
- **Goal:** Turn the aggregated JSON summary into a clean, readable HTML table where any row with `fileCount > threshold` is visually highlighted (`WARNING`) and errors show as `ERROR`.
- **Boomi Components:** `Data Process` (Custom Scripting - Groovy) to render the HTML email body + dynamic email subject.
- **Visible Result:** Your inbox receives the full HTML table report with realistic counts and highlighted warning rows.

### Chunk 6: Extensions, Daily Scheduling & 4-Node Molecule Deployment
- **Goal:** Make credentials/recipients/thresholds configurable per environment (DEV vs. higher environments), schedule daily execution, and deploy safely to the 4-node Molecule.
- **Boomi Components:** Process Extensions (Connections, Dynamic Process Properties), Packaged Component, Deployment, Atom Management Schedule.
- **Visible Result:** Process is deployed and scheduled to run automatically every day without manual intervention.
