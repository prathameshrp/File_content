import java.util.Properties
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Normalizes Dynamic Process Properties populated from Cross Reference Table (CRT)
 * and resets per-location scan counters/status before running Try/Catch.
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
thresh  = (thresh != null && !thresh.trim().isEmpty()) ? thresh.trim() : defaultThresholdStr

ExecutionUtil.setDynamicProcessProperty("DPP_LOC_NAME", locName, false)
ExecutionUtil.setDynamicProcessProperty("DPP_LOC_TYPE", locType, false)
ExecutionUtil.setDynamicProcessProperty("DPP_CONN_KEY", connKey, false)
ExecutionUtil.setDynamicProcessProperty("DPP_DIR", dir, false)
ExecutionUtil.setDynamicProcessProperty("DPP_FILTER", filter, false)
ExecutionUtil.setDynamicProcessProperty("DPP_THRESHOLD", thresh, false)

// Reset per-location scan outputs
ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", "0", false)
ExecutionUtil.setDynamicProcessProperty("DPP_STATUS", "OK", false)
ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_MSG", "", false)

for (int i = 0; i < dataContext.getDataCount(); i++) {
    dataContext.storeStream(dataContext.getStream(i), dataContext.getProperties(i))
}
if (dataContext.getDataCount() == 0) {
    dataContext.storeStream(new ByteArrayInputStream("ok".getBytes("UTF-8")), new Properties())
}
