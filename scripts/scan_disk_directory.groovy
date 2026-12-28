import java.util.ArrayList
import java.util.HashSet
import java.util.List
import java.util.Properties
import java.util.Set
import java.util.logging.Logger
import java.util.regex.Pattern
import java.io.File
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Read-only local/shared Disk directory file counter.
 * - Compatible with BOTH Groovy 1.5 and Groovy 2.4 in Boomi.
 * - Reads DPP_DIR and DPP_FILTER:
 *     - "*.pdf"     -> top-level directory only (depth 0)
 *     - "*/*.pdf"   -> 1 subdirectory level below DPP_DIR only (depth 1)
 *     - "**/*.pdf"  -> recursive across DPP_DIR and all subdirectories (depth 0+)
 * - Counts regular files only (ignores directory entries; prevents symlink loops).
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

int minDepth = 0
int maxDepth = 0

if (filterPattern.equals("**")) {
    minDepth = 0
    maxDepth = Integer.MAX_VALUE
    filterPattern = "*"
} else if (filterPattern.startsWith("**/")) {
    minDepth = 0
    maxDepth = Integer.MAX_VALUE
    filterPattern = filterPattern.substring(3).trim()
    if (filterPattern.length() == 0) {
        filterPattern = "*"
    }
} else if (filterPattern.startsWith("*/")) {
    minDepth = 1
    maxDepth = 1
    filterPattern = filterPattern.substring(2).trim()
    if (filterPattern.length() == 0) {
        filterPattern = "*"
    }
}

File rootDir = new File(dirPath)
if (!rootDir.exists()) {
    throw new RuntimeException("Directory does not exist: " + dirPath)
}
if (!rootDir.isDirectory()) {
    throw new RuntimeException("Path is not a directory: " + dirPath)
}
if (!rootDir.canRead()) {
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

List dirsToScan = new ArrayList()
List depthsToScan = new ArrayList()
Set visitedDirs = new HashSet()

dirsToScan.add(rootDir)
depthsToScan.add(Integer.valueOf(0))

while (!dirsToScan.isEmpty()) {
    int lastIdx = dirsToScan.size() - 1
    File currentDir = (File) dirsToScan.remove(lastIdx)
    int currentDepth = ((Integer) depthsToScan.remove(lastIdx)).intValue()

    String canonical = currentDir.getCanonicalPath()
    if (visitedDirs.contains(canonical)) {
        continue
    }
    visitedDirs.add(canonical)

    File[] entries = currentDir.listFiles()
    if (entries != null) {
        for (int i = 0; i < entries.length; i++) {
            File entry = entries[i]
            if (entry.isFile()) {
                if (currentDepth >= minDepth && currentDepth <= maxDepth) {
                    if (regexPattern == null || regexPattern.matcher(entry.getName()).matches()) {
                        fileCount++
                    }
                }
            } else if (entry.isDirectory()) {
                skippedDirs++
                if (currentDepth < maxDepth) {
                    dirsToScan.add(entry)
                    depthsToScan.add(Integer.valueOf(currentDepth + 1))
                }
            }
        }
    }
}

ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)
logger.info("scan_disk_directory: dir=" + dirPath + ", filter=" + filterPattern + ", minDepth=" + minDepth + ", maxDepth=" + maxDepth + ", fileCount=" + fileCount + ", dirsSeen=" + skippedDirs)

Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
String summary = "directory=" + dirPath + ", filter=" + filterPattern + ", minDepth=" + minDepth + ", maxDepth=" + maxDepth + ", fileCount=" + fileCount + ", dirsSeen=" + skippedDirs

dataContext.storeStream(
    new ByteArrayInputStream(summary.getBytes("UTF-8")),
    outProps
)
