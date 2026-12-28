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
 *     - "*.pdf"              -> top-level directory only (depth 0)
 *     - "*/*.pdf"            -> all subdirectories 1 level below DPP_DIR (depth 1)
 *     - "{sub1,sub2}/*.pdf"  -> ONLY sub1 and sub2 subdirectories 1 level below (depth 1)
 *     - "DOC*/*.zip"         -> ONLY subdirectories matching DOC* 1 level below (depth 1)
 *     - "**/*.pdf"           -> recursive across DPP_DIR and all subdirectories (depth 0+)
 * - Counts regular files only (ignores directory entries; prevents symlink loops).
 * - Writes result to DPP_FILE_COUNT and logs details to Boomi Process Log.
 */

String globToRegexPart(String glob) {
    StringBuilder sb = new StringBuilder()
    for (int j = 0; j < glob.length(); j++) {
        char c = glob.charAt(j)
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
    return sb.toString()
}

Pattern compileFilterPattern(String patternText) {
    if (patternText == null || patternText.trim().length() == 0 || patternText.trim().equals("*")) {
        return null
    }
    String p = patternText.trim()
    if (p.startsWith("{") && p.endsWith("}") && p.length() > 2) {
        String inner = p.substring(1, p.length() - 1)
        String[] parts = inner.split(",")
        StringBuilder alt = new StringBuilder("^(")
        int added = 0
        for (int k = 0; k < parts.length; k++) {
            String part = parts[k].trim()
            if (part.length() > 0) {
                if (added > 0) {
                    alt.append("|")
                }
                alt.append(globToRegexPart(part))
                added++
            }
        }
        alt.append(')$')
        if (added > 0) {
            return Pattern.compile(alt.toString())
        }
        return null
    }
    return Pattern.compile('^' + globToRegexPart(p) + '$')
}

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
String subdirFilter = "*"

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
} else if (filterPattern.indexOf('/') >= 0) {
    int slashIdx = filterPattern.indexOf('/')
    minDepth = 1
    maxDepth = 1
    subdirFilter = filterPattern.substring(0, slashIdx).trim()
    if (subdirFilter.length() == 0) {
        subdirFilter = "*"
    }
    filterPattern = filterPattern.substring(slashIdx + 1).trim()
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

Pattern regexPattern = compileFilterPattern(filterPattern)
Pattern subdirPattern = compileFilterPattern(subdirFilter)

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
                    if (currentDepth == 0 && subdirPattern != null) {
                        if (!subdirPattern.matcher(entry.getName()).matches()) {
                            continue
                        }
                    }
                    dirsToScan.add(entry)
                    depthsToScan.add(Integer.valueOf(currentDepth + 1))
                }
            }
        }
    }
}

ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)
logger.info("scan_disk_directory: dir=" + dirPath + ", subdirFilter=" + subdirFilter + ", filter=" + filterPattern + ", minDepth=" + minDepth + ", maxDepth=" + maxDepth + ", fileCount=" + fileCount + ", dirsSeen=" + skippedDirs)

Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
String summary = "directory=" + dirPath + ", subdirFilter=" + subdirFilter + ", filter=" + filterPattern + ", minDepth=" + minDepth + ", maxDepth=" + maxDepth + ", fileCount=" + fileCount + ", dirsSeen=" + skippedDirs

dataContext.storeStream(
    new ByteArrayInputStream(summary.getBytes("UTF-8")),
    outProps
)
