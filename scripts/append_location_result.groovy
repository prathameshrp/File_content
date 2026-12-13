import java.util.Properties
import java.io.ByteArrayInputStream
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Appends the current location's scan result (OK, WARNING, or ERROR)
 * into the aggregated JSON array stored in DPP_ALL_RESULTS_JSON.
 */

String locName  = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_NAME") ?: ""
String locType  = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_TYPE") ?: ""
String connKey  = ExecutionUtil.getDynamicProcessProperty("DPP_CONN_KEY") ?: ""
String dir      = ExecutionUtil.getDynamicProcessProperty("DPP_DIR") ?: ""
String filter   = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER") ?: "*"
String status   = ExecutionUtil.getDynamicProcessProperty("DPP_STATUS") ?: "OK"
String errMsg   = ExecutionUtil.getDynamicProcessProperty("DPP_ERROR_MSG") ?: ""

int fileCount = 0
try {
    fileCount = Integer.parseInt((ExecutionUtil.getDynamicProcessProperty("DPP_FILE_COUNT") ?: "0").trim())
} catch (Exception ignored) {
    fileCount = 0
}

int threshold = 100
try {
    threshold = Integer.parseInt((ExecutionUtil.getDynamicProcessProperty("DPP_THRESHOLD") ?: "100").trim())
} catch (Exception ignored) {
    threshold = 100
}

Double percentOfThreshold = null
if ("ERROR".equalsIgnoreCase(status)) {
    status = "ERROR"
    // Keep error message readable inside the HTML table
    errMsg = errMsg.replaceAll("\\s+", " ").trim()
    if (errMsg.length() > 220) {
        errMsg = errMsg.substring(0, 217) + "..."
    }
} else {
    if (threshold > 0) {
        percentOfThreshold = Math.round((fileCount * 100.0d / threshold) * 10.0d) / 10.0d
        status = (fileCount > threshold) ? "WARNING" : "OK"
    } else {
        percentOfThreshold = 0.0d
        status = "OK"
    }
    errMsg = ""
}

String existingJson = ExecutionUtil.getDynamicProcessProperty("DPP_ALL_RESULTS_JSON")
if (existingJson == null || existingJson.trim().isEmpty()) {
    existingJson = "[]"
}

def slurper = new JsonSlurper()
List results = (List) slurper.parseText(existingJson)

results.add([
    locationName      : locName,
    type              : locType,
    connectionKey     : connKey,
    directory         : dir,
    filter            : filter,
    fileCount         : fileCount,
    threshold         : threshold,
    percentOfThreshold: percentOfThreshold,
    status            : status,
    errorMessage      : errMsg
])

String updatedJson = JsonOutput.toJson(results)
ExecutionUtil.setDynamicProcessProperty("DPP_ALL_RESULTS_JSON", updatedJson, false)

dataContext.storeStream(
    new ByteArrayInputStream(updatedJson.getBytes("UTF-8")),
    new Properties()
)
