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
 * Counts actual file documents returned by Boomi Disk v2 (LIST) or SFTP v2 (QUERY).
 * - Ignores subdirectory entries if the connector metadata flags them.
 * - Optionally filters by wildcard pattern in Dynamic Process Property DPP_FILTER (default: "*").
 * - Writes the final integer count to Dynamic Process Property: DPP_FILE_COUNT.
 * - Outputs a single small JSON summary document for clean inspection in Test mode.
 *
 * Note: If a directory has 0 files, Disk v2 LIST / SFTP v2 QUERY returns 0 documents
 * and this script will not run; therefore, always initialize DPP_FILE_COUNT = "0"
 * BEFORE calling the connector.
 */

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

for (int i = 0; i < dataContext.getDataCount(); i++) {
    InputStream is = dataContext.getStream(i)
    String raw = is.getText("UTF-8")?.trim()

    boolean isDir = false
    String fileName = null

    if (raw && raw.startsWith("{")) {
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
