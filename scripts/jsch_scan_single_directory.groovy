import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.boomi.execution.ExecutionUtil
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Properties
import java.util.logging.Logger

/**
 * Drop-in replacement for scan_disk_directory.groovy / Disk v2 shape inside B469_SUB_Daily_FileCount_Monitoring_Scan.
 * - Nothing else in Main/Subprocess, CRT, Document Cache, or Mail needs to change!
 * - Reads DPP_CONN_KEY, DPP_DIR, DPP_FILTER (supports *.zip, */*.pdf, {sub1,sub2}/*.pdf, DOC*/*.zip, **/*.pdf).
 * - Reads credentials from Dynamic Process Properties mapped from your Process Property component.
 * - Runs a read-only remote `find | wc -l` over SSH via JSch and writes the integer to DPP_FILE_COUNT.
 * - Throws RuntimeException on missing dir / permission / SSH errors so existing Try/Catch handles it.
 */

Logger logger = ExecutionUtil.getBaseLogger()

String connKey       = ExecutionUtil.getDynamicProcessProperty("DPP_CONN_KEY") ?: "DISK"
String dirPath       = ExecutionUtil.getDynamicProcessProperty("DPP_DIR") ?: ""
String filterPattern = ExecutionUtil.getDynamicProcessProperty("DPP_FILTER") ?: "*"

connKey = connKey.trim()
dirPath = dirPath.trim()
filterPattern = filterPattern.trim()
if (filterPattern.isEmpty()) {
    filterPattern = "*"
}
if (dirPath.isEmpty()) {
    throw new RuntimeException("Directory path (DPP_DIR) is empty.")
}

// Load credentials from DPPs (mapped from your Process Property component in Init Globals)
String linuxUser = ExecutionUtil.getDynamicProcessProperty("DPP_Username_Linux") ?: ""
String passProd  = ExecutionUtil.getDynamicProcessProperty("DPP_Password_PROD") ?: ""
String passQa    = ExecutionUtil.getDynamicProcessProperty("DPP_Password_QA") ?: ""

// Map ConnectionKey (from CRT) to target server host & credentials
// Replace placeholder hosts with your actual hostnames in Boomi
def servers = [
    DISK        : [host: "qa-node-01.example.com",   port: 22, user: linuxUser, password: passQa],
    QA_NODE_01  : [host: "qa-node-01.example.com",   port: 22, user: linuxUser, password: passQa],
    PROD_NODE_01: [host: "prod-node-01.example.com", port: 22, user: linuxUser, password: passProd],
    PROD_NODE_02: [host: "prod-node-02.example.com", port: 22, user: linuxUser, password: passProd]
]

Map srv = servers[connKey]
if (srv == null) {
    throw new RuntimeException("Unknown SSH server key in script map: " + connKey)
}
if (!srv.user || srv.user.toString().trim().isEmpty() || !srv.password || srv.password.toString().isEmpty()) {
    throw new RuntimeException("Missing SSH credentials in Process Property for " + connKey)
}

// Parse filter depth (top-level vs */*.pdf vs {sub1,sub2}/*.pdf vs **/*.pdf)
int maxDepth = 0
String subdirFilter = "*"
String fileFilter = filterPattern

if (filterPattern == "**") {
    maxDepth = Integer.MAX_VALUE
    fileFilter = "*"
} else if (filterPattern.startsWith("**/")) {
    maxDepth = Integer.MAX_VALUE
    fileFilter = filterPattern.substring(3).trim()
    if (fileFilter.isEmpty()) {
        fileFilter = "*"
    }
} else if (filterPattern.indexOf('/') >= 0) {
    int slashIdx = filterPattern.indexOf('/')
    maxDepth = 1
    subdirFilter = filterPattern.substring(0, slashIdx).trim()
    if (subdirFilter.isEmpty()) {
        subdirFilter = "*"
    }
    fileFilter = filterPattern.substring(slashIdx + 1).trim()
    if (fileFilter.isEmpty()) {
        fileFilter = "*"
    }
}

def shQuote = { String s ->
    return "'" + s.replace("'", "'\"'\"'") + "'"
}

String safeDir = shQuote(dirPath)
String safeFileFilter = shQuote(fileFilter)
String findCmd

if (maxDepth == 0) {
    findCmd = "find ${safeDir} -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
} else if (maxDepth == Integer.MAX_VALUE) {
    findCmd = "find ${safeDir} -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
} else {
    if (subdirFilter == "*") {
        findCmd = "find ${safeDir} -mindepth 2 -maxdepth 2 -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
    } else if (subdirFilter.startsWith("{") && subdirFilter.endsWith("}") && subdirFilter.length() > 2) {
        String[] parts = subdirFilter.substring(1, subdirFilter.length() - 1).split(",")
        List subCmds = []
        parts.each { pt ->
            String t = pt.trim()
            if (t) {
                subCmds << "for d in ${safeDir}/${t}; do [ -d \"\$d\" ] && find \"\$d\" -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null; done"
            }
        }
        findCmd = "{ " + subCmds.join("; ") + "; } | wc -l"
    } else {
        findCmd = "for d in ${safeDir}/${subdirFilter}; do [ -d \"\$d\" ] && find \"\$d\" -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null; done | wc -l"
    }
}

String fullCmd = "if [ ! -d ${safeDir} ]; then echo 'ERR:Directory does not exist'; " +
                 "elif [ ! -r ${safeDir} ]; then echo 'ERR:Read permission denied'; " +
                 "else ${findCmd}; fi"

Session session = null
ChannelExec channel = null

try {
    JSch jsch = new JSch()
    session = jsch.getSession(srv.user.toString(), srv.host.toString(), (srv.port ?: 22) as int)
    session.setPassword(srv.password.toString())
    session.setConfig("StrictHostKeyChecking", "no")
    session.setTimeout(15000)
    session.connect(15000)

    channel = (ChannelExec) session.openChannel("exec")
    channel.setCommand(fullCmd)
    InputStream stdout = channel.getInputStream()
    InputStream stderr = channel.getErrStream()
    channel.connect(15000)

    String outText = stdout.getText("UTF-8")?.trim() ?: ""
    String errText = stderr.getText("UTF-8")?.trim() ?: ""
    while (!channel.isClosed()) {
        Thread.sleep(50)
    }
    int exitCode = channel.getExitStatus()

    if (outText.startsWith("ERR:")) {
        throw new RuntimeException(outText.substring(4))
    }
    if (exitCode != 0 && outText.isEmpty()) {
        throw new RuntimeException(errText ?: ("SSH command failed with exit " + exitCode))
    }

    int fileCount = Integer.parseInt(outText.trim())
    ExecutionUtil.setDynamicProcessProperty("DPP_FILE_COUNT", String.valueOf(fileCount), false)
    logger.info("jsch_scan_single_directory: connKey=" + connKey + ", host=" + srv.host + ", dir=" + dirPath + ", filter=" + filterPattern + ", fileCount=" + fileCount)

    Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
    String summary = "connKey=" + connKey + ", host=" + srv.host + ", dir=" + dirPath + ", filter=" + filterPattern + ", fileCount=" + fileCount
    dataContext.storeStream(new ByteArrayInputStream(summary.getBytes("UTF-8")), outProps)
} finally {
    if (channel != null && channel.isConnected()) {
        try { channel.disconnect() } catch (Exception ignored) {}
    }
    if (session != null && session.isConnected()) {
        try { session.disconnect() } catch (Exception ignored) {}
    }
}
