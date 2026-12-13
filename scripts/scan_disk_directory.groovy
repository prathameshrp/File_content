import java.util.Properties
import java.io.ByteArrayInputStream
import java.nio.file.DirectoryStream
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.nio.file.Paths
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Read-only local/shared Disk directory file counter using Java NIO.
 * - Reads DPP_DIR and DPP_FILTER (glob wildcard, e.g. "*" or "*.csv").
 * - Counts regular files only (ignores subdirectories).
 * - Writes result to DPP_FILE_COUNT.
 * - Throws a clear RuntimeException if the directory is missing/unreadable so
 *   Boomi Try/Catch records an ERROR row in the report.
 */

String dirPath = ExecutionUtil.getDynamicProcessProperty("DPP_DIR")
String filterPattern = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")

if (dirPath == null || dirPath.trim().isEmpty()) {
    throw new RuntimeException("Disk directory path (DPP_DIR) is empty.")
}
dirPath = dirPath.trim()

if (filterPattern == null || filterPattern.trim().isEmpty()) {
    filterPattern = "*"
} else {
    filterPattern = filterPattern.trim()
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

int fileCount = 0
int skippedDirs = 0
DirectoryStream<Path> stream = null

try {
    stream = Files.newDirectoryStream(dir)
    for (Path entry : stream) {
        if (Files.isRegularFile(entry)) {
            if (filterPattern == "*" || matcher.matches(entry.getFileName())) {
                fileCount++
            }
        } else if (Files.isDirectory(entry)) {
            skippedDirs++
        }
    }
} finally {
    if (stream != null) {
        stream.close()
    }
}

ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)

String summaryJson = JsonOutput.toJson([
    directory  : dirPath,
    filter     : filterPattern,
    fileCount  : fileCount,
    skippedDirs: skippedDirs
])

dataContext.storeStream(
    new ByteArrayInputStream(summaryJson.getBytes("UTF-8")),
    new Properties()
)
