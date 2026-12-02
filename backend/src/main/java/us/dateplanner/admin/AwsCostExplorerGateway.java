package us.dateplanner.admin;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.costexplorer.CostExplorerClient;
import software.amazon.awssdk.services.costexplorer.model.DateInterval;
import software.amazon.awssdk.services.costexplorer.model.Granularity;
import software.amazon.awssdk.services.costexplorer.model.GetCostAndUsageRequest;
import software.amazon.awssdk.services.costexplorer.model.GetCostAndUsageResponse;
import software.amazon.awssdk.services.costexplorer.model.GroupDefinition;
import software.amazon.awssdk.services.costexplorer.model.GroupDefinitionType;
import software.amazon.awssdk.services.costexplorer.model.MetricValue;
import software.amazon.awssdk.services.costexplorer.model.ResultByTime;

@Component
class AwsCostExplorerGateway implements CostExplorerGateway {

    @Override
    public List<Group> dailyCostByService(String region, String accessKeyId, String secretAccessKey,
                                          String startDate, String endDate) {
        // Cost Explorer is a global service served from us-east-1 only, regardless of AWS_REGION.
        try (CostExplorerClient client = CostExplorerClient.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(AwsCloudWatchLogsGateway.credentials(accessKeyId, secretAccessKey))
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(AwsCloudWatchLogsGateway.API_CALL_TIMEOUT)
                        .apiCallAttemptTimeout(AwsCloudWatchLogsGateway.API_CALL_TIMEOUT)
                        .build())
                .build()) {
            GetCostAndUsageResponse res = client.getCostAndUsage(GetCostAndUsageRequest.builder()
                    .timePeriod(DateInterval.builder().start(startDate).end(endDate).build())
                    .granularity(Granularity.DAILY)
                    .metrics("UnblendedCost")
                    .groupBy(GroupDefinition.builder().type(GroupDefinitionType.DIMENSION).key("SERVICE").build())
                    .build());
            List<Group> out = new ArrayList<>();
            for (ResultByTime bucket : res.resultsByTime()) {
                String date = bucket.timePeriod() == null ? "" : bucket.timePeriod().start();
                for (software.amazon.awssdk.services.costexplorer.model.Group g : bucket.groups()) {
                    String service = g.keys().isEmpty() ? "Other" : g.keys().get(0);
                    MetricValue mv = g.metrics().get("UnblendedCost");
                    out.add(new Group(date, service, mv == null ? null : mv.amount()));
                }
            }
            return out;
        }
    }
}
