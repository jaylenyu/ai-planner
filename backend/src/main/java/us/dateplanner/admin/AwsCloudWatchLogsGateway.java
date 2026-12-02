package us.dateplanner.admin;

import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsRequest;

@Component
class AwsCloudWatchLogsGateway implements CloudWatchLogsGateway {

    static final Duration API_CALL_TIMEOUT = Duration.ofSeconds(10);

    static AwsCredentialsProvider credentials(String accessKeyId, String secretAccessKey) {
        if (accessKeyId != null && !accessKeyId.isBlank() && secretAccessKey != null && !secretAccessKey.isBlank()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey));
        }
        return DefaultCredentialsProvider.create();
    }

    @Override
    public List<Event> filterLogEvents(String region, String accessKeyId, String secretAccessKey,
                                       String logGroupName, String filterPattern, int limit) {
        try (CloudWatchLogsClient client = CloudWatchLogsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials(accessKeyId, secretAccessKey))
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(API_CALL_TIMEOUT)
                        .apiCallAttemptTimeout(API_CALL_TIMEOUT)
                        .build())
                .build()) {
            FilterLogEventsRequest.Builder req = FilterLogEventsRequest.builder().logGroupName(logGroupName).limit(limit);
            if (filterPattern != null) {
                req.filterPattern(filterPattern);
            }
            return client.filterLogEvents(req.build()).events().stream()
                    .map(e -> new Event(e.timestamp(), e.message()))
                    .toList();
        }
    }
}
