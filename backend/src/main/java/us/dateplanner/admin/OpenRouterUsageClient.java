package us.dateplanner.admin;

/** Boundary around GET https://openrouter.ai/api/v1/auth/key (faked in tests). */
public interface OpenRouterUsageClient {

    /** Non-2xx response; message is "HTTP &lt;status&gt;" like the original. */
    class HttpStatusException extends RuntimeException {
        public HttpStatusException(int status) {
            super("HTTP " + status);
        }
    }

    /** data.usage of the key info. */
    double fetchUsage(String apiKey);
}
