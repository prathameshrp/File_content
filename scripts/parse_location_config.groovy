import java.util.Properties
import java.io.InputStream
import java.io.ByteArrayInputStream
import groovy.json.JsonSlurper
import com.boomi.execution.ExecutionUtil

/**
 * Reads 1 location config JSON document, sets Dynamic Process Properties (DPP_*)
 * for the current scan iteration, and resets counters/status to clean defaults.
 */

String defaultThresholdStr = ExecutionUtil.getDynamicProcessProperty("DPP_DEFAULT_THRESHOLD")
if (defaultThresholdStr == null || defaultThresholdStr.trim().isEmpty()) {
    defaultThresholdStr = "100"
} else {
    defaultThresholdStr = defaultThresholdStr.trim()
}

def slurper = new JsonSlurper()

for (int i = 0; i < dataContext.getDataCount(); i++) {
    InputStream is = dataContext.getStream(i)
    Properties props = dataContext.getProperties(i)
    String raw = is.getText("UTF-8")
    raw = (raw != null) ? raw.trim() : ""

    def item = slurper.parseText(raw)

    String locName = (item.locationName != null) ? item.locationName.toString().trim() : "Unnamed Location"
    String locType = (item.type != null) ? item.type.toString().trim().toUpperCase() : "DISK"
    String connKey = (item.connectionKey != null) ? item.connectionKey.toString().trim() : locType
    String dir     = (item.directory != null) ? item.directory.toString().trim() : ""

    String filter = "*"
    if (item.filter != null && !item.filter.toString().trim().isEmpty()) {
        filter = item.filter.toString().trim()
    }

    String threshold = defaultThresholdStr
    if (item.threshold != null && !item.threshold.toString().trim().isEmpty()) {
        threshold = item.threshold.toString().trim()
    }

    ExecutionUtil.setDynamicProcessProperty("DPP_LOC_NAME", locName, false)
    ExecutionUtil.setDynamicProcessProperty("DPP_LOC_TYPE", locType, false)
    ExecutionUtil.setDynamicProcessProperty("DPP_CONN_KEY", connKey, false)
    ExecutionUtil.setDynamicProcessProperty("DPP_DIR", dir, false)
    ExecutionUtil.setDynamicProcessProperty("DPP_FILTER", filter, false)
    ExecutionUtil.setDynamicProcessProperty("DPP_THRESHOLD", threshold, false)

    // Reset per-location scan outputs
    ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", "0", false)
    ExecutionUtil.setDynamicProcessProperty("DPP_STATUS", "OK", false)
    ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_MSG", "", false)

    dataContext.storeStream(
        new ByteArrayInputStream(raw.getBytes("UTF-8")),
        props
    )
}
