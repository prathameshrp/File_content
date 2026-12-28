import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties
import com.boomi.execution.ExecutionUtil

/**
 * Computes elapsed execution time from DPP_START_TIME_STR (format: yyyy-MM-dd HH:mm:ss.SSS)
 * and stores a human-readable duration in DPP_EXECUTION_DURATION (e.g. "4.2 sec" or "1m 14s").
 * Compatible with BOTH Groovy 1.5 and Groovy 2.4.
 */

String startStr = ExecutionUtil.getDynamicProcessProperty("DPP_START_TIME_STR")
String durationText = "N/A"

if (startStr != null && startStr.trim().length() > 0) {
    try {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS")
        Date startDate = sdf.parse(startStr.trim())
        long diffMs = System.currentTimeMillis() - startDate.getTime()
        if (diffMs < 0L) {
            diffMs = 0L
        }

        if (diffMs < 1000L) {
            durationText = diffMs + " ms"
        } else if (diffMs < 60000L) {
            double secs = Math.round((diffMs / 1000.0d) * 10.0d) / 10.0d
            durationText = secs + " sec"
        } else {
            long totalSec = diffMs / 1000L
            long mins = totalSec / 60L
            long remSec = totalSec % 60L
            durationText = mins + "m " + remSec + "s"
        }
    } catch (Exception ignored) {
        durationText = "N/A"
    }
}

ExecutionUtil.setDynamicProcessProperty("DPP_EXECUTION_DURATION", durationText, false)

for (int i = 0; i < dataContext.getDataCount(); i++) {
    dataContext.storeStream(dataContext.getStream(i), dataContext.getProperties(i))
}
