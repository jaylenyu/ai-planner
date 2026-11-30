package us.dateplanner.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Converts the Prisma-style {@code DATABASE_URL} (postgresql://user:pass@host:port/db?schema=public)
 * into spring.datasource.url/username/password. A URL that already starts with "jdbc:" is used as-is.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String raw = environment.getProperty("DATABASE_URL");
        if (raw == null || raw.isBlank()) {
            return;
        }
        Map<String, Object> props = new LinkedHashMap<>(convert(raw.trim()));
        environment.getPropertySources().addFirst(new MapPropertySource("databaseUrl", props));
    }

    static Map<String, Object> convert(String raw) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (raw.startsWith("jdbc:")) {
            props.put("spring.datasource.url", raw);
            return props;
        }
        URI uri = URI.create(raw.replaceFirst("^postgres(ql)?://", "http://"));
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            int idx = userInfo.indexOf(':');
            String user = idx >= 0 ? userInfo.substring(0, idx) : userInfo;
            props.put("spring.datasource.username", decode(user));
            if (idx >= 0) {
                props.put("spring.datasource.password", decode(userInfo.substring(idx + 1)));
            }
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 5432;
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://")
                .append(uri.getHost()).append(':').append(port).append(path);
        String query = convertQuery(uri.getRawQuery());
        if (!query.isEmpty()) {
            jdbc.append('?').append(query);
        }
        props.put("spring.datasource.url", jdbc.toString());
        return props;
    }

    /** Maps Prisma-only query params (schema, connect_timeout) and drops those pgjdbc does not know. */
    private static String convertQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String pair : rawQuery.split("&")) {
            String[] kv = pair.split("=", 2);
            String key = kv[0];
            String value = kv.length > 1 ? kv[1] : "";
            String mapped = switch (key) {
                case "schema" -> "currentSchema";
                case "connect_timeout" -> "connectTimeout";
                case "connection_limit", "pool_timeout", "pgbouncer", "statement_cache_size", "socket_timeout" -> null;
                default -> key;
            };
            if (mapped == null) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append('&');
            }
            out.append(mapped).append('=').append(value);
        }
        return out.toString();
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }
}
