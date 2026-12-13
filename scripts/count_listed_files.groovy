import java.util.Properties
import java.io.InputStream
import java.io.ByteArrayInputStream
import java.nio.file.FileSystems
import java.nio.file.PathMatcher
import java.nio.file.Paths
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Counts files returned by:
 * - Legacy SFTP (GET): counts documents directly without loading file payloads into memory.
 * - Disk v2 (LIST) / SFTP v2 (QUERY): parses metadata JSON, skips directories, and applies DPP_FILTER.
 *
 * Writes final count to Dynamic Process Property: DPP_FILE_COUNT.
 */

String locType = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_TYPE")
locType = (locType != null) ? locType.trim().toUpperCase() : ""

int docCount = dataContext.getDataCount()

// Fast, low-memory path for Legacy SFTP (GET) where connector already filtered files
if (locType == "SFTP_LEGACY") {
    ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(docCount), false)
    String summaryJson = JsonOutput.toJson([
        fileCount: docCount,
        mode     : "SFTP_LEGACY_DOC_COUNT"
    ])
    dataContext.storeStream(
        new ByteArrayInputStream(summaryJson.getBytes("UTF-8")),
        new Properties()
    )
    return
}

String filterPattern = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")
if (filterPattern == null || filterPattern.trim().isEmpty()) {
    filterPattern = "*"
} else {
    filterPattern = filterPattern.trim()
}

PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + filterPattern)

int fileCount = 0
int skippedDirs = 0
int skippedFilter = 0
def slurper = new JsonSlurper()

for (int i = 0; i < docCount; i++) {
    InputStream is = dataContext.getStream(i)
    String raw = is.getText("UTF-8")
    raw = (raw != null) ? raw.trim() : ""

    boolean isDir = false
    String fileName = null

    if (raw.startsWith("{")) {
        try {
            def parsed = slurper.parseText(raw)
            if (parsed instanceof Map) {
                isDir = (parsed.isDirectory instanceof Boolean && parsed.isDirectory) ||
                        (parsed.directory instanceof Boolean && parsed.directory) ||
                        (String.valueOf(parsed.type).equalsIgnoreCase("DIRECTORY")) ||
                        (String.valueOf(parsed.fileType).equalsIgnoreCase("DIRECTORY"))

                fileName = parsed.fileName ?: parsed.name ?: parsed.filename
            }
        } catch (Exception ignored) {
            isDir = false
        }
    }

    if (isDir) {
        skippedDirs++
        continue
    }

    if (filterPattern != "*" && fileName != null && !fileName.toString().trim().isEmpty()) {
        if (!matcher.matches(Paths.get(fileName.toString().trim()).getFileName())) {
            skippedFilter++
            continue
        }
    }

    fileCount++
}

ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)

String summaryJson = JsonOutput.toJson([
    fileCount    : fileCount,
    skippedDirs  : skippedDirs,
    skippedFilter: skippedFilter,
    filter       : filterPattern
])

dataContext.storeStream(
    new ByteArrayInputStream(summaryJson.getBytes("UTF-8")),
    new Properties()
)
