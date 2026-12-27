import java.util.Properties
import java.util.logging.Logger
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Formats 1 HTML <tr> row (Process Name | Mount Location | File Count)
 * and appends it to DPP_HTML_ROWS.
 * - Highlights ONLY the File Count cell in yellow when fileCount > threshold.
 * - Highlights ONLY the File Count cell in soft red when DPP_STATUS == "ERROR".
 * - Compatible with BOTH Groovy 1.5 and Groovy 2.4.
 */

Logger logger = ExecutionUtil.getBaseLogger()

String processName = ExecutionUtil.getDynamicProcessProperty("DPP_PROCESS_NAME")
String dirPath     = ExecutionUtil.getDynamicProcessProperty("DPP_DIR")
String status      = ExecutionUtil.getDynamicProcessProperty("DPP_STATUS")
String errMsg      = ExecutionUtil.getDynamicProcessProperty("DPP_ERROR_MSG")
String countStr    = ExecutionUtil.getDynamicProcessProperty("DPP_FILE_COUNT")
String threshStr   = ExecutionUtil.getDynamicProcessProperty("DPP_THRESHOLD")
String locType     = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_TYPE")
String connKey     = ExecutionUtil.getDynamicProcessProperty("DPP_CONN_KEY")
String filterStr   = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")

if (processName == null) { processName = "" }
if (dirPath == null)     { dirPath = "" }
if (status == null)      { status = "OK" }
if (errMsg == null)      { errMsg = "" }
if (countStr == null || countStr.trim().length() == 0) { countStr = "0" }
if (threshStr == null || threshStr.trim().length() == 0) { threshStr = "100" }

int fileCount = 0
try {
    fileCount = Integer.parseInt(countStr.trim())
} catch (Exception ignored) {
    fileCount = 0
}

int threshold = 100
try {
    threshold = Integer.parseInt(threshStr.trim())
} catch (Exception ignored) {
    threshold = 100
}

String displayCount = String.valueOf(fileCount)
String cellStyle = ""

if ("ERROR".equalsIgnoreCase(status.trim())) {
    String cleanErr = errMsg.replaceAll("\\s+", " ").trim()
    if (cleanErr.length() > 200) {
        cleanErr = cleanErr.substring(0, 197) + "..."
    }
    displayCount = "ERROR: " + cleanErr
    cellStyle = "background-color:#fde8e8;"
} else if (fileCount > threshold) {
    cellStyle = "background-color:#fef08a;font-weight:bold;"
}

String safeProc = processName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
String safeDir  = dirPath.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
String safeCnt  = displayCount.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

String rowHtml = "<tr>" +
    "<td style=\"border:1px solid #d0d7de;padding:8px 10px;\">" + safeProc + "</td>" +
    "<td style=\"border:1px solid #d0d7de;padding:8px 10px;font-family:monospace;\">" + safeDir + "</td>" +
    "<td style=\"border:1px solid #d0d7de;padding:8px 10px;" + cellStyle + "\">" + safeCnt + "</td>" +
    "</tr>"

String existingRows = ExecutionUtil.getDynamicProcessProperty("DPP_HTML_ROWS")
if (existingRows == null) {
    existingRows = ""
}

ExecutionUtil.setDynamicProcessProperty("DPP_HTML_ROWS", existingRows + rowHtml, false)

logger.info("format_and_append_row: proc=" + processName + ", type=" + locType + ", connKey=" + connKey + ", dir=" + dirPath + ", filter=" + filterStr + ", count=" + fileCount + ", threshold=" + threshold + ", status=" + status)

Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
dataContext.storeStream(new ByteArrayInputStream("appended".getBytes("UTF-8")), outProps)
