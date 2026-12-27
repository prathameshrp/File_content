import java.util.Properties
import java.util.logging.Logger
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.io.InputStream
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Counts files returned by Legacy SFTP (GET), Disk v2 (LIST), or SFTP v2 (QUERY).
 * - Compatible with BOTH Groovy 1.5 and Groovy 2.4 in Boomi (no external JSON imports).
 * - For Legacy SFTP / Legacy Disk (GET): counts documents directly without reading payloads.
 * - For Disk v2 (LIST) / SFTP v2 (QUERY): parses metadata JSON, skips directories, and applies DPP_FILTER.
 * - Writes final count to DPP_FILE_COUNT and logs details to Boomi Process Log.
 */

Logger logger = ExecutionUtil.getBaseLogger()

String locType = ExecutionUtil.getDynamicProcessProperty("DPP_LOC_TYPE")
locType = (locType != null) ? locType.trim().toUpperCase() : ""

int docCount = dataContext.getDataCount()
Properties outProps = (docCount > 0) ? dataContext.getProperties(0) : new Properties()

if (locType.equals("SFTP_LEGACY") || locType.equals("SFTP") || locType.equals("DISK_LEGACY")) {
    ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(docCount), false)
    logger.info("count_listed_files: mode=LEGACY_DOC_COUNT, locType=" + locType + ", fileCount=" + docCount)
    String summary = "mode=LEGACY_DOC_COUNT, locType=" + locType + ", fileCount=" + docCount
    dataContext.storeStream(new ByteArrayInputStream(summary.getBytes("UTF-8")), outProps)
} else {
    String filterPattern = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER")
    if (filterPattern == null || filterPattern.trim().length() == 0) {
        filterPattern = "*"
    } else {
        filterPattern = filterPattern.trim()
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

    Pattern dirPattern = Pattern.compile('"isDirectory"\\s*:\\s*true|"directory"\\s*:\\s*true|"type"\\s*:\\s*"DIRECTORY"|"fileType"\\s*:\\s*"DIRECTORY"', Pattern.CASE_INSENSITIVE)
    Pattern namePattern = Pattern.compile('"(?:fileName|name|filename)"\\s*:\\s*"([^"]*)"')

    int fileCount = 0
    int skippedDirs = 0
    int skippedFilter = 0

    for (int i = 0; i < docCount; i++) {
        InputStream is = dataContext.getStream(i)
        String raw = is.getText("UTF-8")
        raw = (raw != null) ? raw.trim() : ""

        boolean isDir = false
        String fileName = null

        if (raw.startsWith("{")) {
            if (dirPattern.matcher(raw).find()) {
                isDir = true
            }
            Matcher nm = namePattern.matcher(raw)
            if (nm.find()) {
                fileName = nm.group(1)
            }
        }

        if (isDir) {
            skippedDirs++
            continue
        }

        if (regexPattern != null && fileName != null && fileName.trim().length() > 0) {
            String baseName = fileName.trim()
            int slashIdx = Math.max(baseName.lastIndexOf('/'), baseName.lastIndexOf('\\'))
            if (slashIdx >= 0) {
                baseName = baseName.substring(slashIdx + 1)
            }
            if (!regexPattern.matcher(baseName).matches()) {
                skippedFilter++
                continue
            }
        }

        fileCount++
    }

    ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)
    logger.info("count_listed_files: filter=" + filterPattern + ", fileCount=" + fileCount + ", skippedDirs=" + skippedDirs + ", skippedFilter=" + skippedFilter)

    String summary = "filter=" + filterPattern + ", fileCount=" + fileCount + ", skippedDirs=" + skippedDirs + ", skippedFilter=" + skippedFilter
    dataContext.storeStream(new ByteArrayInputStream(summary.getBytes("UTF-8")), outProps)
}
