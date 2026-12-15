import java.util.Properties
import java.io.ByteArrayInputStream
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import com.boomi.execution.ExecutionUtil

/**
 * Emits 1 JSON document per non-DISK (SFTP) row from DPP_CRT_ROWS_JSON,
 * sorted by connectionKey so all folders for the same SFTP server run together.
 */

String crtJson = ExecutionUtil.getDynamicProcessProperty("DPP_CRT_ROWS_JSON")
if (crtJson == null || crtJson.trim().isEmpty()) {
    crtJson = "[]"
}

def slurper = new JsonSlurper()
List crtRows = (List) slurper.parseText(crtJson)

List sftpRows = crtRows.findAll { row ->
    String t = (row.type != null) ? row.type.toString().trim().toUpperCase() : ""
    return t != "DISK"
}

// Group rows by connectionKey (and then locationName)
sftpRows.sort { a, b ->
    String ca = (a.connectionKey != null) ? a.connectionKey.toString() : ""
    String cb = (b.connectionKey != null) ? b.connectionKey.toString() : ""
    int cmp = ca.compareTo(cb)
    if (cmp != 0) {
        return cmp
    }
    String la = (a.locationName != null) ? a.locationName.toString() : ""
    String lb = (b.locationName != null) ? b.locationName.toString() : ""
    return la.compareTo(lb)
}

sftpRows.each { row ->
    String singleJson = JsonOutput.toJson(row)
    dataContext.storeStream(
        new ByteArrayInputStream(singleJson.getBytes("UTF-8")),
        new Properties()
    )
}
