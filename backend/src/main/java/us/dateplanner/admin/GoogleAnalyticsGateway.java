package us.dateplanner.admin;

import com.google.analytics.data.v1beta.BetaAnalyticsDataClient;
import com.google.analytics.data.v1beta.BetaAnalyticsDataSettings;
import com.google.analytics.data.v1beta.DateRange;
import com.google.analytics.data.v1beta.Dimension;
import com.google.analytics.data.v1beta.Metric;
import com.google.analytics.data.v1beta.OrderBy;
import com.google.analytics.data.v1beta.RunReportRequest;
import com.google.analytics.data.v1beta.RunReportResponse;
import com.google.api.gax.core.FixedCredentialsProvider;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import jakarta.annotation.PreDestroy;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class GoogleAnalyticsGateway implements Ga4Gateway {

    static final String SCOPE = "https://www.googleapis.com/auth/analytics.readonly";
    static final Duration TIMEOUT = Duration.ofSeconds(15);

    private Auth clientAuth;
    private BetaAnalyticsDataClient client;

    @Override
    public synchronized List<Row> runReport(Auth auth, String property, Query q) {
        BetaAnalyticsDataClient c = client(auth);
        RunReportRequest.Builder req = RunReportRequest.newBuilder().setProperty(property)
                .addDateRanges(DateRange.newBuilder().setStartDate(q.startDate()).setEndDate(q.endDate()));
        q.dimensions().forEach(d -> req.addDimensions(Dimension.newBuilder().setName(d)));
        q.metrics().forEach(m -> req.addMetrics(Metric.newBuilder().setName(m)));
        if (q.limit() != null) {
            req.setLimit(q.limit());
        }
        if (q.orderByName() != null) {
            OrderBy.Builder ob = OrderBy.newBuilder().setDesc(q.desc());
            if (q.orderByMetric()) {
                ob.setMetric(OrderBy.MetricOrderBy.newBuilder().setMetricName(q.orderByName()));
            } else {
                ob.setDimension(OrderBy.DimensionOrderBy.newBuilder().setDimensionName(q.orderByName()));
            }
            req.addOrderBys(ob);
        }
        RunReportResponse res = c.runReport(req.build());
        return res.getRowsList().stream()
                .map(r -> new Row(
                        r.getDimensionValuesList().stream().map(v -> v.getValue()).toList(),
                        r.getMetricValuesList().stream().map(v -> v.getValue()).toList()))
                .toList();
    }

    private BetaAnalyticsDataClient client(Auth auth) {
        if (client != null && auth.equals(clientAuth)) {
            return client;
        }
        close();
        try {
            GoogleCredentials credentials;
            if (auth.keyFile() != null) {
                try (InputStream in = new FileInputStream(auth.keyFile())) {
                    credentials = GoogleCredentials.fromStream(in);
                }
            } else {
                credentials = ServiceAccountCredentials.fromPkcs8(null, auth.clientEmail(), auth.privateKey(), null, List.of(SCOPE));
            }
            credentials = credentials.createScoped(List.of(SCOPE));
            BetaAnalyticsDataSettings.Builder settings = BetaAnalyticsDataSettings.newBuilder()
                    .setCredentialsProvider(FixedCredentialsProvider.create(credentials));
            settings.runReportSettings().setSimpleTimeoutNoRetriesDuration(TIMEOUT);
            client = BetaAnalyticsDataClient.create(settings.build());
            clientAuth = auth;
            return client;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PreDestroy
    synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
            clientAuth = null;
        }
    }
}
