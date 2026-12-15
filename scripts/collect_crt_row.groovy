import java.util.Properties
import java.io.ByteArrayInputStream
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Collects one enabled CRT row (already looked up into DPP_* properties)
 * into the JSON array stored in DPP_CRT_ROWS_JSON.
 * No Disk or SFTP I/O happens during the CRT read loop.
 */

String defaultThresholdStr = ExecutionUtil.getDynamicProcessProperty("DPP_DEFAULT_THRESHOLD")
if (defaultThresholdStr == null || defaultThresholdStr.trim().isEmpty()) {
    defaultThresholdStr = "100"
} else {
    defaultThresholdStr = defaultThresholdStr.trim()
}

String locName = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_NAME")
String locType = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_TYPE")
String connKey = ExecutionUtil.getDynamicProcessProperty("DPP_CONN_KEY")
String dir     = ExecutionUtil.getDynamicProcessProperty("DPP_DIR")
String filter  = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")
String thresh  = ExecutionUtil.getDynamicProcessProperty("DPP_THRESHOLD")

locName = (locName != null && !locName.trim().isEmpty()) ? locName.trim() : "Unnamed Location"
locType = (locType != null && !locType.trim().isEmpty()) ? locType.trim().toUpperCase() : "DISK"
connKey = (connKey != null && !connKey.trim().isEmpty()) ? connKey.trim() : locType
dir     = (dir != null) ? dir.trim() : ""
filter  = (filter != null && !filter.trim().isEmpty()) ? filter.trim() : "*"

int threshold = 100
try {
    String t = (thresh != null && !thresh.trim().isEmpty()) ? thresh.trim() : defaultThresholdStr
    threshold = Integer.parseInt(t)
} catch (Exception ignored) {
    threshold = 100
}

String existingJson = ExecutionUtil.getDynamicProcessProperty("DPP_CRT_ROWS_JSON")
if (existingJson == null || existingJson.trim().isEmpty()) {
    existingJson = "[]"
}

def slurper = new JsonSlurper()
List rows = (List) slurper.parseText(existingJson)

rows.add([
    locationName : locName,
    type         : locType,
    connectionKey: connKey,
    directory    : dir,
    filter       : filter,
    threshold    : threshold
])

ExecutionUtil.setDynamicProcessProperty("DPP_CRT_ROWS_JSON", JsonOutput.toJson(rows), false)

for (int i = 0; i < dataContext.getDataCount(); i++) {
    dataContext.storeStream(dataContext.getStream(i), dataContext.getProperties(i))
}
if (dataContext.getDataCount() == 0) {
    dataContext.storeStream(new ByteArrayInputStream("collected".getBytes("UTF-8")), new Properties())
}
