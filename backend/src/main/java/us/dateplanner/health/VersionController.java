package us.dateplanner.health;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/version. Public, so it only reports the app version and a fixed runtime marker ("java", which the deploy
 * smoke test greps for); JVM version and OS are deliberately not exposed.
 */
@RestController
public class VersionController {

    @GetMapping("/version")
    public Map<String, Object> version() {
        String implVersion = VersionController.class.getPackage().getImplementationVersion();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", implVersion != null ? implVersion : "0.0.1");
        body.put("runtime", "java");
        return body;
    }
}
