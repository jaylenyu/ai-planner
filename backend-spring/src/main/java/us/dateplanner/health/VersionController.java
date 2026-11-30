package us.dateplanner.health;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/version. Nest returned {version, node, platform}; "node" becomes the Java runtime version. */
@RestController
public class VersionController {

    @GetMapping("/version")
    public Map<String, Object> version() {
        String implVersion = VersionController.class.getPackage().getImplementationVersion();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", implVersion != null ? implVersion : "0.0.1");
        body.put("node", "java " + System.getProperty("java.version"));
        body.put("platform", System.getProperty("os.name").toLowerCase());
        return body;
    }
}
