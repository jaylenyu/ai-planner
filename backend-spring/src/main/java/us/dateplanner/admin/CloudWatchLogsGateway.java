package us.dateplanner.admin;

import java.util.List;

/** Boundary around the AWS CloudWatch Logs SDK (faked in tests). */
public interface CloudWatchLogsGateway {

    /** timestamp is epoch millis (nullable), message may be null. */
    record Event(Long timestamp, String message) {}

    List<Event> filterLogEvents(String region, String accessKeyId, String secretAccessKey,
                                String logGroupName, String filterPattern, int limit);
}
