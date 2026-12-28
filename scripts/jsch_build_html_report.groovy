import com.boomi.execution.ExecutionUtil
import groovy.json.JsonSlurper
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

/**
 * Formats JSON output from jsch_collect_file_counts.groovy into the styled HTML email:
 * - Title + Timestamp + Execution Time (from DPP_START_TIME_STR)
 * - Greeting + Table (Process Name | Mount Location | File Count)
 * - Yellow cell highlight (#fef08a) when WARNING (count > threshold)
 * - Soft red cell highlight (#fde8e8) when ERROR
 * - Legend + Signature
 *
 * Also sets DPP_HAS_ERRORS ("true"/"false") and DPP_WARNING_COUNT for subject tagging if needed.
 */

String escHtml(String s) {
    if (s == null) return ""
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")
}

String rawJson = ""
if (dataContext.getDataCount() > 0) {
    rawJson = dataContext.getStream(0).getText("UTF-8")?.trim() ?: "[]"
}

List rows = rawJson ? (List) new JsonSlurper().parseText(rawJson) : []

// Compute Execution Duration
String startStr = ExecutionUtil.getDynamicProcessProperty("DPP_START_TIME_STR")
String durationText = "N/A"
if (startStr != null && !startStr.trim().isEmpty()) {
    try {
        Date startDate = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").parse(startStr.trim())
        long diffMs = Math.max(0L, System.currentTimeMillis() - startDate.getTime())
        if (diffMs < 1000L) {
            durationText = "${diffMs} ms"
        } else if (diffMs < 60000L) {
            double secs = Math.round((diffMs / 1000.0d) * 10.0d) / 10.0d
            durationText = "${secs} sec"
        } else {
            long totalSec = (long) (diffMs / 1000L)
            durationText = "${(long)(totalSec / 60L)}m ${totalSec % 60L}s"
        }
    } catch (Exception ignored) {
        durationText = "N/A"
    }
}

String generatedAt = new SimpleDateFormat("dd-MMM-yyyy HH:mm:ss z").format(new Date())

int warnCount = 0
int errCount = 0
StringBuilder rowsHtml = new StringBuilder()

rows.each { row ->
    String st = (row.status ?: "OK").toString().toUpperCase()
    String cellStyle = ""
    if (st == "ERROR") {
        errCount++
        cellStyle = "background-color: #fde8e8;"
    } else if (st == "WARNING") {
        warnCount++
        cellStyle = "background-color: #fef08a; font-weight: bold;"
    }

    rowsHtml.append("<tr>")
        .append("<td style=\"border: 1px solid #d0d7de; padding: 8px 10px;\">").append(escHtml(row.processName?.toString())).append("</td>")
        .append("<td style=\"border: 1px solid #d0d7de; padding: 8px 10px; font-family: monospace;\">").append(escHtml(row.mountLocation?.toString())).append("</td>")
        .append("<td style=\"border: 1px solid #d0d7de; padding: 8px 10px; ").append(cellStyle).append("\">").append(escHtml(row.fileCount?.toString())).append("</td>")
        .append("</tr>\n")
}

ExecutionUtil.setDynamicProcessProperty("DPP_EXECUTION_DURATION", durationText, false)
ExecutionUtil.setDynamicProcessProperty("DPP_WARNING_COUNT", String.valueOf(warnCount), false)
ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_COUNT", String.valueOf(errCount), false)

String statusTag = "[OK]"
if (errCount > 0) {
    statusTag = "[ERROR - " + errCount + " Failed]"
} else if (warnCount > 0) {
    statusTag = "[WARNING - " + warnCount + " Exceeded]"
}
ExecutionUtil.setDynamicProcessProperty("DPP_STATUS_TAG", statusTag, false)

// Update DPP_MAIL_SUBJECT if present so inbox shows [OK] / [WARNING] / [ERROR]
String baseSubject = ExecutionUtil.getDynamicProcessProperty("DPP_MAIL_SUBJECT")
if (baseSubject != null && !baseSubject.trim().isEmpty()) {
    ExecutionUtil.setDynamicProcessProperty("DPP_MAIL_SUBJECT", statusTag + " " + baseSubject.trim(), false)
}

String alertBanner = ""
if (errCount > 0 || warnCount > 0) {
    String bg = (errCount > 0) ? "#fde8e8" : "#fef08a"
    String bd = (errCount > 0) ? "#f5c2c7" : "#fde047"
    alertBanner = "<div style=\"margin: 0 0 14px 0; padding: 10px 12px; background-color: ${bg}; border: 1px solid ${bd}; border-radius: 4px; font-size: 12px;\">" +
                  "<strong>Attention:</strong> ${warnCount} location(s) exceeded threshold, ${errCount} location(s) reported errors." +
                  "</div>"
}

String html = """<!DOCTYPE html>
<html>
<body style="margin:0; padding:16px; font-family: Arial, Helvetica, sans-serif; font-size: 13px; color: #222; background-color: #f6f8fa;">
  <div style="max-width: 820px; margin: 0 auto; background-color: #ffffff; border: 1px solid #d0d7de; border-radius: 6px; overflow: hidden;">
    <div style="background-color: #1f2937; color: #ffffff; padding: 14px 18px;">
      <h2 style="margin: 0; font-size: 16px; font-weight: 600;">Daily File Count Monitoring Report</h2>
      <p style="margin: 4px 0 0 0; font-size: 12px; color: #d1d5db;">Report Generated: ${escHtml(generatedAt)} &nbsp;|&nbsp; Execution Time: ${escHtml(durationText)}</p>
    </div>

    <div style="padding: 18px;">
      <p style="margin: 0 0 10px 0;">Hi Team,</p>
      <p style="margin: 0 0 14px 0;">Please find below today's automated daily file count summary across monitored Disk and SFTP locations:</p>
      ${alertBanner}

      <table border="0" cellpadding="8" cellspacing="0" style="border-collapse: collapse; width: 100%; border: 1px solid #d0d7de;">
        <thead>
          <tr style="background-color: #2c3e50; color: #ffffff; text-align: left;">
            <th style="border: 1px solid #d0d7de; padding: 8px 10px;">Process Name</th>
            <th style="border: 1px solid #d0d7de; padding: 8px 10px;">Mount Location</th>
            <th style="border: 1px solid #d0d7de; padding: 8px 10px; width: 170px;">File Count</th>
          </tr>
        </thead>
        <tbody>
          ${rowsHtml.toString()}
        </tbody>
      </table>

      <p style="margin: 12px 0 16px 0; font-size: 11px; color: #6b7280;">
        Legend: <span style="background-color: #fef08a; color: #222; padding: 2px 6px; font-weight: bold;">Yellow Cell = Exceeded Threshold</span>
        &nbsp;
        <span style="background-color: #fde8e8; color: #222; padding: 2px 6px;">Red Cell = Connection / Path Error</span>
      </p>

      <p style="margin: 16px 0 4px 0;">Regards,</p>
      <p style="margin: 0; font-weight: bold;">Boomi Integration Support</p>
      <p style="margin: 10px 0 0 0; font-size: 11px; color: #6b7280;">This is an automated monitoring notification generated by Boomi Integration.</p>
    </div>
  </div>
</body>
</html>"""

Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
dataContext.storeStream(new ByteArrayInputStream(html.getBytes("UTF-8")), outProps)
