package us.dateplanner.admin;

import java.util.List;

/** Boundary around the Google Analytics Data API (faked in tests). */
public interface Ga4Gateway {

    /** Either keyFile, or clientEmail + privateKey (PEM with real newlines). */
    record Auth(String keyFile, String clientEmail, String privateKey) {}

    /** orderBy: null, or a dimension/metric name with desc flag. */
    record Query(String startDate, String endDate, List<String> dimensions, List<String> metrics,
                 Integer limit, String orderByName, boolean orderByMetric, boolean desc) {}

    record Row(List<String> dimensions, List<String> metrics) {}

    List<Row> runReport(Auth auth, String property, Query query);
}
