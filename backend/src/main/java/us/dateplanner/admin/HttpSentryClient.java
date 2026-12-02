package us.dateplanner.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
class HttpSentryClient implements SentryClient {

    static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Pattern URL_IN_BRACKETS = Pattern.compile("<([^>]+)>");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    @Override
    public List<Issue> fetchUnresolvedIssues(String authToken, String org, List<String> projects) {
        // Original: one AbortController (5s) shared by all projects, fetched concurrently.
        List<CompletableFuture<List<Issue>>> futures = projects.stream()
                .map(p -> CompletableFuture.supplyAsync(() -> fetchProject(authToken, org, p)))
                .toList();
        try {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            futures.forEach(f -> f.cancel(true));
            throw new SentryTimeoutException();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SentryException("Sentry API 요청에 실패했습니다.");
        } catch (ExecutionException e) {
            futures.forEach(f -> f.cancel(true));
            Throwable cause = e.getCause();
            if (cause instanceof SentryException se) {
                throw se;
            }
            if (cause instanceof HttpTimeoutException) {
                throw new SentryTimeoutException();
            }
            throw new SentryException(cause.getMessage() == null ? "Sentry API 요청에 실패했습니다." : cause.getMessage());
        }
        List<Issue> all = new ArrayList<>();
        futures.forEach(f -> all.addAll(f.join()));
        return all;
    }

    private List<Issue> fetchProject(String token, String org, String project) {
        List<Issue> issues = new ArrayList<>();
        String url = "https://sentry.io/api/0/projects/" + org + "/" + project + "/issues/?query=is:unresolved&per_page=100";
        while (url != null) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
                    .header("Authorization", "Bearer " + token).header("Accept", "application/json").GET().build();
            HttpResponse<String> res;
            try {
                res = http.send(req, HttpResponse.BodyHandlers.ofString());
            } catch (HttpTimeoutException e) {
                throw new SentryTimeoutException();
            } catch (IOException e) {
                throw new SentryException(e.getMessage() == null ? "Sentry API 요청에 실패했습니다." : e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SentryException("Sentry API 요청에 실패했습니다.");
            }
            if (res.statusCode() / 100 != 2) {
                throw new SentryException("Sentry API 요청에 실패했습니다. (" + res.statusCode() + ")");
            }
            try {
                for (JsonNode n : MAPPER.readTree(res.body())) {
                    issues.add(new Issue(text(n, "id"), text(n, "title"), text(n, "count"), text(n, "firstSeen"),
                            text(n, "lastSeen"), text(n, "permalink")));
                }
            } catch (IOException e) {
                throw new SentryException("Sentry API 요청에 실패했습니다.");
            }
            url = nextPageUrl(res.headers().firstValue("link").orElse(null));
        }
        return issues;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    static String nextPageUrl(String linkHeader) {
        if (linkHeader == null) {
            return null;
        }
        for (String part : linkHeader.split(",")) {
            String p = part.trim();
            if (p.contains("rel=\"next\"") && p.contains("results=\"true\"")) {
                Matcher m = URL_IN_BRACKETS.matcher(p);
                return m.find() ? m.group(1) : null;
            }
        }
        return null;
    }
}
