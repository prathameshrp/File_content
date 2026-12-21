import java.util.Properties
import java.util.logging.Logger
import java.util.regex.Pattern
import java.io.File
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Read-only local/shared Disk directory file counter.
 * - Compatible with BOTH Groovy 1.5 and Groovy 2.4 in Boomi.
 * - Reads DPP_DIR and DPP_FILTER (wildcard, e.g. "*" or "*.csv").
 * - Counts regular files only (ignores subdirectories).
 * - Writes result to DPP_FILE_COUNT and logs details to Boomi Process Log.
 */

Logger logger = ExecutionUtil.getBaseLogger()

String dirPath = ExecutionUtil.getDynamicProcessProperty("DPP_DIR")
String filterPattern = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")

if (dirPath == null || dirPath.trim().length() == 0) {
    throw new RuntimeException("Disk directory path (DPP_DIR) is empty.")
}
dirPath = dirPath.trim()

if (filterPattern == null || filterPattern.trim().length() == 0) {
    filterPattern = "*"
} else {
    filterPattern = filterPattern.trim()
}

File dir = new File(dirPath)
if (!dir.exists()) {
    throw new RuntimeException("Directory does not exist: " + dirPath)
}
if (!dir.isDirectory()) {
    throw new RuntimeException("Path is not a directory: " + dirPath)
}
if (!dir.canRead()) {
    throw new RuntimeException("Read permission denied on directory: " + dirPath)
}

Pattern regexPattern = null
if (!filterPattern.equals("*")) {
    StringBuilder sb = new StringBuilder('^')
    for (int j = 0; j < filterPattern.length(); j++) {
        char c = filterPattern.charAt(j)
        if (c == (char) '*') {
            sb.append('.*')
        } else if (c == (char) '?') {
            sb.append('.')
        } else if ('\\.[]{}()+-^$|'.indexOf((int) c) >= 0) {
            sb.append('\\').append(c)
        } else {
            sb.append(c)
        }
    }
    sb.append('$')
    regexPattern = Pattern.compile(sb.toString())
}

int fileCount = 0
int skippedDirs = 0
File[] entries = dir.listFiles()

if (entries != null) {
    for (int i = 0; i < entries.length; i++) {
        File entry = entries[i]
        if (entry.isFile()) {
            if (regexPattern == null || regexPattern.matcher(entry.getName()).matches()) {
                fileCount++
            }
        } else if (entry.isDirectory()) {
            skippedDirs++
        }
    }
}

ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)
logger.info("scan_disk_directory: dir=" + dirPath + ", filter=" + filterPattern + ", fileCount=" + fileCount + ", skippedDirs=" + skippedDirs)

Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
String summary = "directory=" + dirPath + ", filter=" + filterPattern + ", fileCount=" + fileCount + ", skippedDirs=" + skippedDirs

dataContext.storeStream(
    new ByteArrayInputStream(summary.getBytes("UTF-8")),
    outProps
)
