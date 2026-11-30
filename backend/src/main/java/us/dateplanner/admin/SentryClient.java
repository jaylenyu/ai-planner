package us.dateplanner.admin;

import java.util.List;

/** Boundary around the Sentry REST API (faked in tests). */
public interface SentryClient {

    /** count is the raw string Sentry returns. */
    record Issue(String id, String title, String count, String firstSeen, String lastSeen, String permalink) {}

    /** Thrown for failed responses (message mirrors the NestJS text). */
    class SentryException extends RuntimeException {
        public SentryException(String message) {
            super(message);
        }
    }

    /** Thrown when the overall deadline is exceeded. */
    class SentryTimeoutException extends SentryException {
        public SentryTimeoutException() {
            super("Sentry API 요청 시간이 초과되었습니다.");
        }
    }

    /** All unresolved issues of every project (following Link pagination), within one overall timeout. */
    List<Issue> fetchUnresolvedIssues(String authToken, String org, List<String> projects);
}
