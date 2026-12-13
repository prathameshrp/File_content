import java.util.Properties
import java.io.InputStream
import java.io.ByteArrayInputStream
import groovy.json.JsonSlurper
import groovy.json.JsonOutput

/**
 * Splits a JSON array of monitored location configs into 1 Boomi document per enabled location.
 * Skips any entry where "enabled" is explicitly false.
 */

def slurper = new JsonSlurper()

for (int i = 0; i < dataContext.getDataCount(); i++) {
    InputStream is = dataContext.getStream(i)
    Properties props = dataContext.getProperties(i)
    String raw = is.getText("UTF-8")?.trim()

    if (!raw) {
        continue
    }

    def parsed = slurper.parseText(raw)
    List items = (parsed instanceof List) ? parsed : [parsed]

    items.each { item ->
        if (item instanceof Map) {
            boolean isEnabled = (item.enabled == null) ? true : Boolean.parseBoolean(item.enabled.toString())
            if (isEnabled) {
                String singleJson = JsonOutput.toJson(item)
                dataContext.storeStream(
                    new ByteArrayInputStream(singleJson.getBytes("UTF-8")),
                    props
                )
            }
        }
    }
}
