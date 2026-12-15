import java.util.Properties
import java.io.ByteArrayInputStream
import java.nio.file.DirectoryStream
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.nio.file.Paths
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Scans ALL DISK locations from DPP_CRT_ROWS_JSON in a SINGLE execution.
 * - Read-only Java NIO directory listing (ignores subdirectories).
 * - Applies each row's wildcard filter (e.g. "*" or "*.csv").
 * - Catches missing/unreadable folder errors per row (marks status = "ERROR")
 *   without stopping other Disk locations.
 * - Appends all Disk results into DPP_ALL_RESULTS_JSON.
 */

def slurper = new JsonSlurper()

String crtJson = ExecutionUtil.getDynamicProcessProperty("DPP_CRT_ROWS_JSON")
if (crtJson == null || crtJson.trim().isEmpty()) {
    crtJson = "[]"
}
List crtRows = (List) slurper.parseText(crtJson)

String resultsJson = ExecutionUtil.getDynamicProcessProperty("DPP_ALL_RESULTS_JSON")
if (resultsJson == null || resultsJson.trim().isEmpty()) {
    resultsJson = "[]"
}
List results = (List) slurper.parseText(resultsJson)

int diskScanned = 0

crtRows.each { row ->
    String locType = (row.type != null) ? row.type.toString().trim().toUpperCase() : ""
    if (locType != "DISK") {
        return
    }
    diskScanned++

    String locName = (row.locationName != null) ? row.locationName.toString() : "Unnamed Disk"
    String connKey = (row.connectionKey != null) ? row.connectionKey.toString() : "DISK"
    String dirPath = (row.directory != null) ? row.directory.toString().trim() : ""
    String filterPattern = (row.filter != null && !row.filter.toString().trim().isEmpty()) ? row.filter.toString().trim() : "*"

    int threshold = 100
    try {
        threshold = Integer.parseInt(String.valueOf(row.threshold))
    } catch (Exception ignored) {
        threshold = 100
    }

    int fileCount = 0
    String status = "OK"
    String errMsg = ""
    Double percentOfThreshold = null

    try {
        if (dirPath.isEmpty()) {
            throw new RuntimeException("Disk directory path is empty.")
        }

        Path dir = Paths.get(dirPath)
        if (!Files.exists(dir)) {
            throw new RuntimeException("Directory does not exist: " + dirPath)
        }
        if (!Files.isDirectory(dir)) {
            throw new RuntimeException("Path is not a directory: " + dirPath)
        }
        if (!Files.isReadable(dir)) {
            throw new RuntimeException("Read permission denied on directory: " + dirPath)
        }

        PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + filterPattern)
        DirectoryStream stream = null

        try {
            stream = Files.newDirectoryStream(dir)
            for (Path entry : stream) {
                if (Files.isRegularFile(entry)) {
                    if (filterPattern == "*" || matcher.matches(entry.getFileName())) {
                        fileCount++
                    }
                }
            }
        } finally {
            if (stream != null) {
                stream.close()
            }
        }

        if (threshold > 0) {
            percentOfThreshold = Math.round((fileCount * 100.0d / threshold) * 10.0d) / 10.0d
            status = (fileCount > threshold) ? "WARNING" : "OK"
        } else {
            percentOfThreshold = 0.0d
            status = "OK"
        }
    } catch (Exception e) {
        status = "ERROR"
        errMsg = (e.getMessage() != null) ? e.getMessage() : e.toString()
        errMsg = errMsg.replaceAll("\\s+", " ").trim()
        if (errMsg.length() > 220) {
            errMsg = errMsg.substring(0, 217) + "..."
        }
    }

    results.add([
        locationName      : locName,
        type              : locType,
        connectionKey     : connKey,
        directory         : dirPath,
        filter            : filterPattern,
        fileCount         : fileCount,
        threshold         : threshold,
        percentOfThreshold: percentOfThreshold,
        status            : status,
        errorMessage      : errMsg
    ])
}

ExecutionUtil.setDynamicProcessProperty("DPP_ALL_RESULTS_JSON", JsonOutput.toJson(results), false)

String summary = JsonOutput.toJson([diskLocationsScanned: diskScanned])
dataContext.storeStream(
    new ByteArrayInputStream(summary.getBytes("UTF-8")),
    new Properties()
)
