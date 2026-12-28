import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.boomi.execution.ExecutionUtil
import groovy.json.JsonOutput
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Properties
import java.util.Vector
import java.util.logging.Logger
import java.util.regex.Pattern

/**
 * Unified JSch File Count Collector (SSH + SFTP) — Groovy 2.4
 * - Connects ONCE per server (reuses single JSch Session for all paths on that server).
 * - Supports mode: "SSH" (remote find | wc -l, zero bytes transferred)
 *            and "SFTP" (ChannelSftp.ls metadata only, for SFTP-only MFT/MQFTP endpoints).
 * - Deduplicates identical (serverKey + directory + filter) scans automatically.
 * - Supports filters: "*.zip", "*/*.pdf", "{sub1,sub2}/*.pdf", "DOC*/*.zip", "**/*.pdf".
 * - Outputs a JSON array of scan results for jsch_build_html_report.groovy.
 *
 * NOTE: Store all real usernames/passwords in a Boomi Process Property component
 *       (Password type, Extensible) and map them to DPP_* before this shape.
 */

Logger logger = ExecutionUtil.getBaseLogger()

// 1. Load credentials from Dynamic Process Properties (never hardcode passwords!)
def creds = [
    USER_LINUX : ExecutionUtil.getDynamicProcessProperty("DPP_Username_Linux") ?: "",
    PASS_PROD  : ExecutionUtil.getDynamicProcessProperty("DPP_Password_PROD") ?: "",
    PASS_QA    : ExecutionUtil.getDynamicProcessProperty("DPP_Password_QA") ?: "",
    USER_MFT   : ExecutionUtil.getDynamicProcessProperty("DPP_Username_MFT") ?: "",
    PASS_MFT   : ExecutionUtil.getDynamicProcessProperty("DPP_Password_MFT") ?: ""
]

// 2. Define servers (replace placeholders with your actual hostnames in Boomi)
def servers = [
    PROD_NODE_01: [host: "prod-node-01.example.com", port: 22, mode: "SSH",  user: creds.USER_LINUX, password: creds.PASS_PROD],
    PROD_NODE_02: [host: "prod-node-02.example.com", port: 22, mode: "SSH",  user: creds.USER_LINUX, password: creds.PASS_PROD],
    QA_NODE_01  : [host: "qa-node-01.example.com",   port: 22, mode: "SSH",  user: creds.USER_LINUX, password: creds.PASS_QA],
    SFTP_MFT    : [host: "mft-sftp.example.com",     port: 22, mode: "SFTP", user: creds.USER_MFT,   password: creds.PASS_MFT]
]

// 3. Define monitored locations (add all 20-30+ locations here)
def targets = [
    [processName: "B168_process", serverKey: "PROD_NODE_01", directory: "/mnt/tc-msgbroker/protonwave/FluidTopic",            filter: "*.zip",            threshold: 50, enabled: true],
    [processName: "B168_tmp",     serverKey: "PROD_NODE_01", directory: "/mnt/tc-msgbroker/protonwave/FluidTopic/tmp",        filter: "*/*.zip",          threshold: 50, enabled: true],
    [processName: "B330_process", serverKey: "SFTP_MFT",     directory: "/mnt/SiebelFS_UAT/AlfrescoAttachmentsOutput/Metadata", filter: "*.properties.xml", threshold: 50, enabled: true],
    [processName: "QA_Logs",      serverKey: "QA_NODE_01",   directory: "/appboomi/BOOMIATOMSPHERE/logs",                     filter: "*.log",            threshold: 25, enabled: true]
]

// --- Helper: Wildcard / {sub1,sub2} to Java Regex ---
def globToRegexPart = { String glob ->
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

def compileFilterPattern = { String patternText ->
    if (patternText == null || patternText.trim().isEmpty() || patternText.trim() == "*") {
        return null
    }
    String p = patternText.trim()
    if (p.startsWith("{") && p.endsWith("}") && p.length() > 2) {
        String[] parts = p.substring(1, p.length() - 1).split(",")
        StringBuilder alt = new StringBuilder("^(")
        int added = 0
        for (int k = 0; k < parts.length; k++) {
            String part = parts[k].trim()
            if (!part.isEmpty()) {
                if (added > 0) alt.append("|")
                alt.append(globToRegexPart(part))
                added++
            }
        }
        alt.append(')$')
        return (added > 0) ? Pattern.compile(alt.toString()) : null
    }
    return Pattern.compile('^' + globToRegexPart(p) + '$')
}

def parseFilterSpec = { String rawFilter ->
    String f = (rawFilter != null && !rawFilter.trim().isEmpty()) ? rawFilter.trim() : "*"
    int minDepth = 0
    int maxDepth = 0
    String subdirFilter = "*"
    String fileFilter = f

    if (f == "**") {
        minDepth = 0
        maxDepth = Integer.MAX_VALUE
        fileFilter = "*"
    } else if (f.startsWith("**/")) {
        minDepth = 0
        maxDepth = Integer.MAX_VALUE
        fileFilter = f.substring(3).trim() ?: "*"
    } else if (f.indexOf('/') >= 0) {
        int slashIdx = f.indexOf('/')
        minDepth = 1
        maxDepth = 1
        subdirFilter = f.substring(0, slashIdx).trim() ?: "*"
        fileFilter = f.substring(slashIdx + 1).trim() ?: "*"
    }
    return [minDepth: minDepth, maxDepth: maxDepth, subdirFilter: subdirFilter, fileFilter: fileFilter]
}

// Shell single-quote escaper for SSH command safety
def shQuote = { String s ->
    return "'" + s.replace("'", "'\"'\"'") + "'"
}

// --- SSH Remote Find Counter (1 command per directory) ---
def countViaSsh = { Session session, String dirPath, Map spec ->
    String safeDir = shQuote(dirPath)
    String safeFileFilter = shQuote(spec.fileFilter)
    String findCmd

    if (spec.maxDepth == 0) {
        findCmd = "find ${safeDir} -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
    } else if (spec.maxDepth == Integer.MAX_VALUE) {
        findCmd = "find ${safeDir} -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
    } else {
        // Depth 1 (e.g. */*.pdf, DOC*/*.zip, {sub1,sub2}/*.pdf)
        String sf = spec.subdirFilter
        if (sf == "*") {
            findCmd = "find ${safeDir} -mindepth 2 -maxdepth 2 -type f -name ${safeFileFilter} 2>/dev/null | wc -l"
        } else if (sf.startsWith("{") && sf.endsWith("}") && sf.length() > 2) {
            String[] parts = sf.substring(1, sf.length() - 1).split(",")
            List subCmds = []
            parts.each { pt ->
                String t = pt.trim()
                if (t) {
                    subCmds << "for d in ${safeDir}/${t}; do [ -d \"\$d\" ] && find \"\$d\" -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null; done"
                }
            }
            findCmd = "{ " + subCmds.join("; ") + "; } | wc -l"
        } else {
            findCmd = "for d in ${safeDir}/${sf}; do [ -d \"\$d\" ] && find \"\$d\" -maxdepth 1 -type f -name ${safeFileFilter} 2>/dev/null; done | wc -l"
        }
    }

    String fullCmd = "if [ ! -d ${safeDir} ]; then echo 'ERR:Directory does not exist'; " +
                     "elif [ ! -r ${safeDir} ]; then echo 'ERR:Read permission denied'; " +
                     "else ${findCmd}; fi"

    ChannelExec channel = (ChannelExec) session.openChannel("exec")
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
    channel.disconnect()

    if (outText.startsWith("ERR:")) {
        throw new RuntimeException(outText.substring(4))
    }
    if (exitCode != 0 && outText.isEmpty()) {
        throw new RuntimeException(errText ?: ("SSH command failed with exit " + exitCode))
    }
    return Integer.parseInt(outText.trim())
}

// --- SFTP ChannelSftp.ls Counter (metadata only, zero file bytes downloaded) ---
def countViaSftp = { ChannelSftp sftp, String dirPath, Map spec ->
    // Verify root folder exists first
    sftp.lstat(dirPath)

    Pattern fileRegex = compileFilterPattern(spec.fileFilter)
    Pattern subdirRegex = compileFilterPattern(spec.subdirFilter)

    int count = 0
    List queue = [[path: dirPath, depth: 0]]

    while (!queue.isEmpty()) {
        Map item = (Map) queue.remove(queue.size() - 1)
        String curPath = item.path
        int curDepth = item.depth

        Vector entries = sftp.ls(curPath)
        for (int i = 0; i < entries.size(); i++) {
            ChannelSftp.LsEntry entry = (ChannelSftp.LsEntry) entries.get(i)
            String name = entry.getFilename()
            if (name == "." || name == "..") {
                continue
            }
            if (entry.getAttrs().isDir()) {
                if (curDepth < spec.maxDepth) {
                    if (curDepth == 0 && subdirRegex != null && !subdirRegex.matcher(name).matches()) {
                        continue
                    }
                    String childPath = curPath.endsWith("/") ? (curPath + name) : (curPath + "/" + name)
                    queue << [path: childPath, depth: curDepth + 1]
                }
            } else {
                if (curDepth >= spec.minDepth && curDepth <= spec.maxDepth) {
                    if (fileRegex == null || fileRegex.matcher(name).matches()) {
                        count++
                    }
                }
            }
        }
    }
    return count
}

// --- Main Execution: Group targets by serverKey so each server connects ONCE ---
List enabledTargets = targets.findAll { it.enabled != false }
Map byServer = enabledTargets.groupBy { it.serverKey }

Map scanCache = [:]  // Deduplicates identical (serverKey|dir|filter)
Map resultsByIndex = [:]

// Collect error summaries for Process Log & subject status tagging
List errorList = []

byServer.each { String serverKey, List serverTargets ->
    Map srv = servers[serverKey]
    if (srv == null) {
        String msg = "Unknown serverKey: " + serverKey
        errorList << msg
        serverTargets.each { t ->
            resultsByIndex[t] = [
                processName  : t.processName,
                mountLocation: t.directory,
                fileCount    : "ERROR: " + msg,
                threshold    : t.threshold,
                status       : "ERROR"
            ]
        }
        return
    }

    if (!srv.user || srv.user.toString().trim().isEmpty() || !srv.password || srv.password.toString().isEmpty()) {
        String msg = "Missing credentials in Process Property for " + serverKey
        errorList << msg
        logger.severe(msg)
        serverTargets.each { t ->
            resultsByIndex[t] = [
                processName  : t.processName,
                mountLocation: t.directory,
                fileCount    : "ERROR: " + msg,
                threshold    : t.threshold,
                status       : "ERROR"
            ]
        }
        return
    }

    Session session = null
    ChannelSftp sftpChannel = null

    try {
        JSch jsch = new JSch()
        session = jsch.getSession(srv.user, srv.host, (srv.port ?: 22) as int)
        session.setPassword(srv.password)
        session.setConfig("StrictHostKeyChecking", "no")
        session.setTimeout(15000)
        session.connect(15000)

        if (srv.mode == "SFTP") {
            sftpChannel = (ChannelSftp) session.openChannel("sftp")
            sftpChannel.connect(15000)
        }

        serverTargets.each { t ->
            String dir = (t.directory != null) ? t.directory.toString().trim() : ""
            if (dir.isEmpty()) {
                String msg = "Directory path is empty for " + t.processName
                errorList << msg
                resultsByIndex[t] = [
                    processName  : t.processName,
                    mountLocation: "(empty)",
                    fileCount    : "ERROR: " + msg,
                    threshold    : t.threshold,
                    status       : "ERROR"
                ]
                logger.severe(msg)
                return
            }
            String filter = (t.filter ?: "*").toString().trim()
            String cacheKey = "${serverKey}|${dir}|${filter}"

            if (scanCache.containsKey(cacheKey)) {
                Map cached = (Map) scanCache[cacheKey]
                resultsByIndex[t] = [
                    processName  : t.processName,
                    mountLocation: dir,
                    fileCount    : cached.fileCount,
                    threshold    : t.threshold,
                    status       : cached.status
                ]
                logger.info("Deduped cache hit for ${t.processName} (${cacheKey}): ${cached.fileCount}")
                return
            }

            try {
                Map spec = parseFilterSpec(filter)
                int count = 0
                if (srv.mode == "SFTP") {
                    count = countViaSftp(sftpChannel, dir, spec)
                } else {
                    count = countViaSsh(session, dir, spec)
                }

                int thresh = (t.threshold != null) ? (t.threshold as int) : 100
                String st = (count > thresh) ? "WARNING" : "OK"
                Map res = [fileCount: String.valueOf(count), status: st]
                scanCache[cacheKey] = res

                resultsByIndex[t] = [
                    processName  : t.processName,
                    mountLocation: dir,
                    fileCount    : String.valueOf(count),
                    threshold    : thresh,
                    status       : st
                ]
                logger.info("Scanned ${t.processName} [${srv.mode}@${srv.host}] ${dir} (${filter}) => ${count} (${st})")
            } catch (Exception e) {
                String msg = (e.message ?: e.toString()).replaceAll("\\s+", " ").trim()
                if (msg.length() > 180) msg = msg.substring(0, 177) + "..."
                Map res = [fileCount: "ERROR: " + msg, status: "ERROR"]
                scanCache[cacheKey] = res
                errorList << "${t.processName} (${dir}): ${msg}"

                resultsByIndex[t] = [
                    processName  : t.processName,
                    mountLocation: dir,
                    fileCount    : res.fileCount,
                    threshold    : t.threshold,
                    status       : "ERROR"
                ]
                logger.severe("Scan error for ${t.processName} (${dir}): ${msg}")
            }
        }
    } catch (Exception connEx) {
        String msg = (connEx.message ?: connEx.toString()).replaceAll("\\s+", " ").trim()
        if (msg.length() > 180) msg = msg.substring(0, 177) + "..."
        errorList << "Server ${serverKey} (${srv.host}): ${msg}"
        serverTargets.each { t ->
            resultsByIndex[t] = [
                processName  : t.processName,
                mountLocation: t.directory,
                fileCount    : "ERROR: Connection failed (${srv.host}): " + msg,
                threshold    : t.threshold,
                status       : "ERROR"
            ]
        }
        logger.severe("Connection error for server ${serverKey} (${srv.host}): ${msg}")
    } finally {
        if (sftpChannel != null && sftpChannel.isConnected()) {
            try { sftpChannel.disconnect() } catch (Exception ignored) {}
        }
        if (session != null && session.isConnected()) {
            try { session.disconnect() } catch (Exception ignored) {}
        }
    }
}

// Set error tracking DPPs for downstream alerting & subject tagging
if (!errorList.isEmpty()) {
    ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_ENCOUNTERED", "true", false)
    ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_MESSAGES", errorList.join("\n"), false)
} else {
    ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_ENCOUNTERED", "false", false)
    ExecutionUtil.setDynamicProcessProperty("DPP_ERROR_MESSAGES", "", false)
}

// Preserve original target ordering from targets list
List orderedResults = enabledTargets.collect { t -> resultsByIndex[t] }

String jsonOut = JsonOutput.toJson(orderedResults)
Properties outProps = (dataContext.getDataCount() > 0) ? dataContext.getProperties(0) : new Properties()
dataContext.storeStream(new ByteArrayInputStream(jsonOut.getBytes("UTF-8")), outProps)
