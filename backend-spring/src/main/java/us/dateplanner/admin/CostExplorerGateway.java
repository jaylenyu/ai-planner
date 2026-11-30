package us.dateplanner.admin;

import java.util.List;

/** Boundary around the AWS Cost Explorer SDK (faked in tests). */
public interface CostExplorerGateway {

    /** One (day, service) cost group; amount is the raw UnblendedCost string (nullable). */
    record Group(String date, String service, String amount) {}

    /** GetCostAndUsage DAILY / UnblendedCost grouped by SERVICE, period [startDate, endDate) as yyyy-MM-dd. */
    List<Group> dailyCostByService(String region, String accessKeyId, String secretAccessKey,
                                   String startDate, String endDate);
}
