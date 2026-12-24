import java.util.Properties
import java.io.ByteArrayInputStream
import com.boomi.execution.ExecutionUtil

/**
 * Increments DPP_ROW_NUM by 1 and clears DPP_LOC_NAME before looping back
 * to the Cross Reference Table lookup (prevents infinite loops if lookup misses).
 */

int current = 1
try {
    String val = ExecutionUtil.getDynamicProcessProperty("DPP_ROW_NUM")
    if (val != null && !val.trim().isEmpty()) {
        current = Integer.parseInt(val.trim())
    }
} catch (Exception ignored) {
    current = 1
}

ExecutionUtil.setDynamicProcessProperty("DPP_ROW_NUM", String.valueOf(current + 1), false)
ExecutionUtil.setDynamicProcessProperty("DPP_LOC_NAME", "", false)
ExecutionUtil.setDynamicProcessProperty("DPP_PROCESS_NAME", "", false)

for (int i = 0; i < dataContext.getDataCount(); i++) {
    dataContext.storeStream(dataContext.getStream(i), dataContext.getProperties(i))
}
if (dataContext.getDataCount() == 0) {
    dataContext.storeStream(new ByteArrayInputStream("next".getBytes("UTF-8")), new Properties())
}
