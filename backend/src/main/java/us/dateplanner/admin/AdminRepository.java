package us.dateplanner.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Native SQL port of the Prisma queries in admin.service.ts. Rows come back as column-name maps (like Prisma
 * objects): timestamps as Instant (UTC), jsonb as parsed JSON, relations hydrated by follow-up queries.
 */
@Repository
public class AdminRepository {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String USER_BRIEF = "SELECT \"id\", \"email\", \"role\", \"adminReadOnly\" FROM \"User\"";
    private static final String USER_RETURNING = " RETURNING \"id\", \"email\", \"role\", \"adminReadOnly\", \"isSuspended\"";

    // Column whitelists: never SELECT * (password, notification flags, rawResponse and other unused columns stay in the DB).
    private static final String USER_COLS = "\"id\", \"email\", \"nickname\", \"role\", \"adminReadOnly\", \"isSuspended\","
            + " \"emailVerified\", \"googleId\", \"kakaoId\", \"naverId\", \"lastLoginAt\", \"createdAt\"";
    private static final String SUBSCRIPTION_COLS = "\"id\", \"userId\", \"planCode\", \"status\", \"currentPeriodEnd\","
            + " \"graceEndsAt\", \"cancelledAt\", \"createdAt\", \"updatedAt\"";
    private static final String PAYMENT_COLS = "\"id\", \"userId\", \"subscriptionId\", \"orderId\", \"paymentKey\", \"amount\","
            + " \"method\", \"status\", \"requestedAt\", \"confirmedAt\", \"failReason\", \"createdAt\", \"updatedAt\"";
    private static final String PLAN_COLS = "\"id\", \"userId\", \"rawInput\", \"mode\", \"summary\", \"categoryId\","
            + " \"workspaceId\", \"createdAt\", \"updatedAt\"";
    private static final String PLAN_ITEM_COLS = "\"id\", \"planId\", \"order\", \"name\", \"lat\", \"lng\", \"type\", \"time\","
            + " \"address\", \"link\", \"source\", \"distanceFromPrev\"";
    private static final String WORKSPACE_COLS = "\"id\", \"name\", \"ownerId\", \"createdAt\", \"updatedAt\"";
    private static final String API_USAGE_COLS = "\"id\", \"userId\", \"endpoint\", \"cost\", \"userAgent\", \"timestamp\"";
    private static final String MEMBER_COLS = "\"id\", \"workspaceId\", \"userId\", \"role\", \"joinedAt\"";

    public record UserState(String id, String role, boolean adminReadOnly, boolean isSuspended) {}

    public record UserFilter(String search, String provider, Boolean emailVerified, String subscriptionStatus) {}

    public record Page(List<Map<String, Object>> items, long total) {}

    public record PlanCount(String userId, long count) {}

    private final NamedParameterJdbcTemplate jdbc;

    public AdminRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- plumbing

    private static final RowMapper<Map<String, Object>> ROW = (rs, n) -> {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            m.put(md.getColumnLabel(i), value(rs, md, i));
        }
        return m;
    };

    private static Object value(ResultSet rs, ResultSetMetaData md, int i) throws SQLException {
        if (md.getColumnType(i) == Types.TIMESTAMP) {
            LocalDateTime t = rs.getObject(i, LocalDateTime.class);
            return t == null ? null : t.toInstant(ZoneOffset.UTC);
        }
        String typeName = md.getColumnTypeName(i);
        if ("jsonb".equals(typeName) || "json".equals(typeName)) {
            String s = rs.getString(i);
            try {
                return s == null ? null : MAPPER.readValue(s, Object.class);
            } catch (JsonProcessingException e) {
                return s;
            }
        }
        Object o = rs.getObject(i);
        if (o == null || o instanceof Number || o instanceof String || o instanceof Boolean) {
            return o;
        }
        return rs.getString(i);
    }

    private static LocalDateTime ts(Instant i) {
        return LocalDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private List<Map<String, Object>> rows(String sql, Map<String, Object> params) {
        return jdbc.query(sql, params, ROW);
    }

    /** Payment rows with paymentKey cut down to its last 6 characters (the full key stays in the DB only). */
    private List<Map<String, Object>> paymentRows(String sql, Map<String, Object> params) {
        List<Map<String, Object>> out = rows(sql, params);
        for (Map<String, Object> p : out) {
            if (p.get("paymentKey") instanceof String k) {
                p.put("paymentKey", "…" + (k.length() > 6 ? k.substring(k.length() - 6) : k));
            }
        }
        return out;
    }

    private long count(String sql, Map<String, Object> params) {
        Long n = jdbc.queryForObject(sql, params, Long.class);
        return n == null ? 0 : n;
    }

    private Optional<Map<String, Object>> one(String sql, Map<String, Object> params) {
        return rows(sql, params).stream().findFirst();
    }

    private Map<String, Map<String, Object>> byId(String sql, Collection<String> ids, String keyColumn) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Map<String, Object> r : rows(sql, Map.of("ids", List.copyOf(ids)))) {
            out.put((String) r.get(keyColumn), r);
        }
        return out;
    }

    private Map<String, Map<String, Object>> userBriefs(Collection<String> ids) {
        return byId(USER_BRIEF + " WHERE \"id\" IN (:ids)", ids.stream().distinct().toList(), "id");
    }

    private static List<String> distinct(List<Map<String, Object>> rows, String key) {
        return rows.stream().map(r -> (String) r.get(key)).filter(v -> v != null).distinct().toList();
    }

    // ---------------------------------------------------------------- summary

    public long countUsers() {
        return count("SELECT count(*) FROM \"User\"", Map.of());
    }

    public long countActiveSubscriptions() {
        return count("SELECT count(*) FROM \"Subscription\" WHERE \"status\" IN ('active', 'grace')", Map.of());
    }

    public long countPlansSince(Instant since) {
        return count("SELECT count(*) FROM \"Plan\" WHERE \"createdAt\" >= :since", Map.of("since", ts(since)));
    }

    public double sumApiUsageCost(Instant from, Instant to) {
        Double sum = jdbc.queryForObject(
                "SELECT coalesce(sum(\"cost\"), 0) FROM \"ApiUsage\" WHERE \"timestamp\" >= :a AND \"timestamp\" <= :b",
                Map.of("a", ts(from), "b", ts(to)), Double.class);
        return sum == null ? 0 : sum;
    }

    /** Payments with user {id,email,role,adminReadOnly} and (optionally) subscription {id,status,planCode}. */
    public List<Map<String, Object>> latestPayments(String status, int limit, boolean withSubscription) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("limit", limit);
        String where = "";
        if (status != null) {
            where = " WHERE \"status\" = :status";
            params.put("status", status);
        }
        List<Map<String, Object>> payments = paymentRows(
                "SELECT " + PAYMENT_COLS + " FROM \"Payment\"" + where + " ORDER BY \"createdAt\" DESC LIMIT :limit", params);
        Map<String, Map<String, Object>> users = userBriefs(distinct(payments, "userId"));
        Map<String, Map<String, Object>> subs = withSubscription
                ? byId("SELECT \"id\", \"status\", \"planCode\" FROM \"Subscription\" WHERE \"id\" IN (:ids)",
                        distinct(payments, "subscriptionId"), "id")
                : Map.of();
        for (Map<String, Object> p : payments) {
            p.put("user", users.get((String) p.get("userId")));
            if (withSubscription) {
                p.put("subscription", subs.get((String) p.get("subscriptionId")));
            }
        }
        return payments;
    }

    public List<Map<String, Object>> recentUsers(int limit) {
        return rows("SELECT \"id\", \"email\", \"role\", \"adminReadOnly\", \"emailVerified\", \"lastLoginAt\", \"createdAt\""
                + " FROM \"User\" ORDER BY \"createdAt\" DESC LIMIT :limit", Map.of("limit", limit));
    }

    // ---------------------------------------------------------------- users

    public Page listUsers(UserFilter f, int offset, int limit) {
        StringBuilder where = new StringBuilder(" WHERE TRUE");
        Map<String, Object> params = new LinkedHashMap<>();
        if (f.search() != null && !f.search().isEmpty()) {
            where.append(" AND (u.\"email\" ILIKE :search OR u.\"id\" ILIKE :search)");
            params.put("search", "%" + f.search() + "%");
        }
        if (f.emailVerified() != null) {
            where.append(" AND u.\"emailVerified\" = :verified");
            params.put("verified", f.emailVerified());
        }
        if ("local".equals(f.provider())) {
            where.append(" AND u.\"googleId\" IS NULL AND u.\"kakaoId\" IS NULL AND u.\"naverId\" IS NULL");
        } else if ("google".equals(f.provider())) {
            where.append(" AND u.\"googleId\" IS NOT NULL");
        } else if ("kakao".equals(f.provider())) {
            where.append(" AND u.\"kakaoId\" IS NOT NULL");
        } else if ("naver".equals(f.provider())) {
            where.append(" AND u.\"naverId\" IS NOT NULL");
        }
        if (f.subscriptionStatus() != null && !f.subscriptionStatus().isEmpty()) {
            where.append(" AND EXISTS (SELECT 1 FROM \"Subscription\" s WHERE s.\"userId\" = u.\"id\" AND s.\"status\" = :subStatus)");
            params.put("subStatus", f.subscriptionStatus());
        }
        long total = count("SELECT count(*) FROM \"User\" u" + where, params);
        Map<String, Object> pageParams = new LinkedHashMap<>(params);
        pageParams.put("limit", limit);
        pageParams.put("offset", offset);
        List<Map<String, Object>> items = rows(
                "SELECT u.\"id\", u.\"email\", u.\"role\", u.\"adminReadOnly\", u.\"emailVerified\", u.\"isSuspended\","
                        + " u.\"lastLoginAt\", u.\"createdAt\", u.\"googleId\", u.\"kakaoId\", u.\"naverId\","
                        + " (SELECT count(*) FROM \"Plan\" x WHERE x.\"userId\" = u.\"id\") AS \"plansCount\","
                        + " (SELECT count(*) FROM \"Payment\" x WHERE x.\"userId\" = u.\"id\") AS \"paymentsCount\","
                        + " (SELECT count(*) FROM \"Notification\" x WHERE x.\"userId\" = u.\"id\") AS \"notificationsCount\""
                        + " FROM \"User\" u" + where + " ORDER BY u.\"createdAt\" DESC LIMIT :limit OFFSET :offset",
                pageParams);
        Map<String, Map<String, Object>> subs = byId(
                "SELECT " + SUBSCRIPTION_COLS + " FROM \"Subscription\" WHERE \"userId\" IN (:ids)", distinct(items, "id"), "userId");
        for (Map<String, Object> u : items) {
            Map<String, Object> counts = new LinkedHashMap<>();
            counts.put("plans", u.remove("plansCount"));
            counts.put("payments", u.remove("paymentsCount"));
            counts.put("notifications", u.remove("notificationsCount"));
            u.put("subscription", subs.get((String) u.get("id")));
            u.put("_count", counts);
        }
        return new Page(items, total);
    }

    /** All user ids; only used to map a demo pseudonym back to a real id. */
    public List<String> allUserIds() {
        return jdbc.queryForList("SELECT \"id\" FROM \"User\"", Map.of(), String.class);
    }

    public Optional<Map<String, Object>> findUserDetail(String userId) {
        Map<String, Object> p = Map.of("id", userId);
        Optional<Map<String, Object>> found = one("SELECT " + USER_COLS + " FROM \"User\" WHERE \"id\" = :id", p);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> user = found.get();

        Map<String, Object> subscription = one("SELECT " + SUBSCRIPTION_COLS + " FROM \"Subscription\" WHERE \"userId\" = :id", p).orElse(null);
        if (subscription != null) {
            subscription.put("payments", paymentRows(
                    "SELECT " + PAYMENT_COLS + " FROM \"Payment\" WHERE \"subscriptionId\" = :sid ORDER BY \"createdAt\" DESC LIMIT 50",
                    Map.of("sid", subscription.get("id"))));
        }
        user.put("subscription", subscription);
        user.put("payments", paymentRows(
                "SELECT " + PAYMENT_COLS + " FROM \"Payment\" WHERE \"userId\" = :id ORDER BY \"createdAt\" DESC LIMIT 50", p));

        List<Map<String, Object>> plans = rows(
                "SELECT " + PLAN_COLS + " FROM \"Plan\" WHERE \"userId\" = :id ORDER BY \"createdAt\" DESC LIMIT 20", p);
        Map<String, Map<String, Object>> planWorkspaces = byId(
                "SELECT " + WORKSPACE_COLS + " FROM \"Workspace\" WHERE \"id\" IN (:ids)", distinct(plans, "workspaceId"), "id");
        for (Map<String, Object> plan : plans) {
            plan.put("workspace", planWorkspaces.get((String) plan.get("workspaceId")));
            plan.put("items", rows("SELECT " + PLAN_ITEM_COLS + " FROM \"PlanItem\" WHERE \"planId\" = :pid ORDER BY \"order\"",
                    Map.of("pid", plan.get("id"))));
        }
        user.put("plans", plans);

        List<Map<String, Object>> owned = rows(
                "SELECT " + WORKSPACE_COLS + " FROM \"Workspace\" WHERE \"ownerId\" = :id ORDER BY \"createdAt\" DESC LIMIT 20", p);
        for (Map<String, Object> w : owned) {
            Map<String, Object> wp = Map.of("wid", w.get("id"));
            w.put("members", membersWithUser(wp));
            w.put("invites", rows("SELECT \"id\", \"email\", \"status\", \"expiresAt\", \"createdAt\" FROM \"WorkspaceInvite\""
                    + " WHERE \"workspaceId\" = :wid ORDER BY \"createdAt\" DESC LIMIT 50", wp));
            w.put("plans", rows("SELECT " + PLAN_COLS + " FROM \"Plan\" WHERE \"workspaceId\" = :wid ORDER BY \"createdAt\" DESC LIMIT 50", wp));
        }
        user.put("ownedWorkspaces", owned);

        Map<String, Object> membership = one("SELECT " + MEMBER_COLS + " FROM \"WorkspaceMember\" WHERE \"userId\" = :id", p).orElse(null);
        if (membership != null) {
            Map<String, Object> wp = Map.of("wid", membership.get("workspaceId"));
            Map<String, Object> workspace = one("SELECT " + WORKSPACE_COLS + " FROM \"Workspace\" WHERE \"id\" = :wid", wp).orElse(null);
            if (workspace != null) {
                workspace.put("owner", userBriefs(List.of((String) workspace.get("ownerId"))).get((String) workspace.get("ownerId")));
                workspace.put("members", membersWithUser(wp));
            }
            membership.put("workspace", workspace);
        }
        user.put("workspaceMembership", membership);
        return Optional.of(user);
    }

    private List<Map<String, Object>> membersWithUser(Map<String, Object> wp) {
        List<Map<String, Object>> members = rows("SELECT " + MEMBER_COLS + " FROM \"WorkspaceMember\" WHERE \"workspaceId\" = :wid LIMIT 50", wp);
        Map<String, Map<String, Object>> users = userBriefs(distinct(members, "userId"));
        members.forEach(m -> m.put("user", users.get((String) m.get("userId"))));
        return members;
    }

    // ---------------------------------------------------------------- role / suspend

    public Optional<UserState> findUserState(String userId) {
        return one("SELECT \"id\", \"role\", \"adminReadOnly\", \"isSuspended\" FROM \"User\" WHERE \"id\" = :id",
                Map.of("id", userId)).map(r -> new UserState((String) r.get("id"), (String) r.get("role"),
                Boolean.TRUE.equals(r.get("adminReadOnly")), Boolean.TRUE.equals(r.get("isSuspended"))));
    }

    public long countActiveAdmins() {
        return count("SELECT count(*) FROM \"User\" WHERE \"role\" = 'ADMIN' AND \"isSuspended\" = FALSE AND \"deletedAt\" IS NULL",
                Map.of());
    }

    public Map<String, Object> updateRole(String userId, String role) {
        return rows("UPDATE \"User\" SET \"role\" = CAST(:role AS \"Role\") WHERE \"id\" = :id" + USER_RETURNING,
                Map.of("role", role, "id", userId)).get(0);
    }

    public Map<String, Object> updateSuspended(String userId, boolean suspended) {
        return rows("UPDATE \"User\" SET \"isSuspended\" = :s WHERE \"id\" = :id" + USER_RETURNING,
                Map.of("s", suspended, "id", userId)).get(0);
    }

    // ---------------------------------------------------------------- billing

    public Map<String, Long> subscriptionStatusCounts() {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map<String, Object> r : rows("SELECT \"status\", count(*) AS \"n\" FROM \"Subscription\" GROUP BY \"status\"", Map.of())) {
            out.put((String) r.get("status"), ((Number) r.get("n")).longValue());
        }
        return out;
    }

    public List<Map<String, Object>> latestSubscriptionsWithUser(int limit) {
        List<Map<String, Object>> subs = rows("SELECT " + SUBSCRIPTION_COLS + " FROM \"Subscription\" ORDER BY \"updatedAt\" DESC LIMIT :limit",
                Map.of("limit", limit));
        Map<String, Map<String, Object>> users = userBriefs(distinct(subs, "userId"));
        subs.forEach(s -> s.put("user", users.get((String) s.get("userId"))));
        return subs;
    }

    // ---------------------------------------------------------------- plans / workspaces

    private static Map<String, Object> countMap(Map<String, Object> row, String... keys) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : keys) {
            m.put(k, row.remove(k + "Count"));
        }
        return m;
    }

    /** Workspaces {id,name,ownerId,createdAt,updatedAt,owner,_count{members,plans,invites}} newest first. */
    public List<Map<String, Object>> listWorkspaces(int offset, int limit) {
        List<Map<String, Object>> ws = rows(workspaceSelect() + " ORDER BY w.\"createdAt\" DESC LIMIT :limit OFFSET :offset",
                Map.of("limit", limit, "offset", offset));
        Map<String, Map<String, Object>> owners = userBriefs(distinct(ws, "ownerId"));
        for (Map<String, Object> w : ws) {
            w.put("owner", owners.get((String) w.get("ownerId")));
            w.put("_count", countMap(w, "members", "plans", "invites"));
        }
        return ws;
    }

    private static String workspaceSelect() {
        return "SELECT w.\"id\", w.\"name\", w.\"ownerId\", w.\"createdAt\", w.\"updatedAt\","
                + " (SELECT count(*) FROM \"WorkspaceMember\" x WHERE x.\"workspaceId\" = w.\"id\") AS \"membersCount\","
                + " (SELECT count(*) FROM \"Plan\" x WHERE x.\"workspaceId\" = w.\"id\") AS \"plansCount\","
                + " (SELECT count(*) FROM \"WorkspaceInvite\" x WHERE x.\"workspaceId\" = w.\"id\") AS \"invitesCount\""
                + " FROM \"Workspace\" w";
    }

    public long countWorkspaces() {
        return count("SELECT count(*) FROM \"Workspace\"", Map.of());
    }

    /** Plans {id,rawInput,mode,summary,createdAt,updatedAt,user,workspace{...,owner,_count{members}}} newest first. */
    public List<Map<String, Object>> listPlans(int offset, int limit) {
        List<Map<String, Object>> plans = rows(
                "SELECT \"id\", \"rawInput\", \"mode\", \"summary\", \"createdAt\", \"updatedAt\", \"userId\", \"workspaceId\""
                        + " FROM \"Plan\" ORDER BY \"createdAt\" DESC LIMIT :limit OFFSET :offset",
                Map.of("limit", limit, "offset", offset));
        Map<String, Map<String, Object>> users = userBriefs(distinct(plans, "userId"));
        Map<String, Map<String, Object>> workspaces = byId(workspaceSelect() + " WHERE w.\"id\" IN (:ids)",
                distinct(plans, "workspaceId"), "id");
        Map<String, Map<String, Object>> owners = userBriefs(distinct(new ArrayList<>(workspaces.values()), "ownerId"));
        for (Map<String, Object> p : plans) {
            Map<String, Object> w = workspaces.get((String) p.remove("workspaceId"));
            if (w != null) {
                w = new LinkedHashMap<>(w);
                w.put("owner", owners.get((String) w.get("ownerId")));
                w.put("_count", Map.of("members", w.get("membersCount")));
                w.remove("membersCount");
                w.remove("plansCount");
                w.remove("invitesCount");
            }
            p.put("workspace", w);
            p.put("user", users.get((String) p.remove("userId")));
        }
        return plans;
    }

    public long countPlans() {
        return count("SELECT count(*) FROM \"Plan\"", Map.of());
    }

    /** Users with strictly more than minExclusive plans created since the given instant. */
    public List<PlanCount> planCountsSince(Instant since, int minExclusive) {
        return rows("SELECT \"userId\", count(*) AS \"n\" FROM \"Plan\" WHERE \"createdAt\" >= :since"
                + " GROUP BY \"userId\" HAVING count(*) > :min", Map.of("since", ts(since), "min", minExclusive))
                .stream().map(r -> new PlanCount((String) r.get("userId"), ((Number) r.get("n")).longValue())).toList();
    }

    public Map<String, Map<String, Object>> findUserBriefs(Collection<String> ids) {
        return userBriefs(ids);
    }

    // ---------------------------------------------------------------- api usage

    /** day (UTC yyyy-MM-dd) -> {count, cost}, ascending by day. */
    public Map<String, Map<String, Object>> apiUsageTotalsByDay(Instant since) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Map<String, Object> r : rows("SELECT to_char(\"timestamp\", 'YYYY-MM-DD') AS \"day\", count(*) AS \"n\","
                + " sum(\"cost\") AS \"cost\" FROM \"ApiUsage\" WHERE \"timestamp\" >= :since GROUP BY 1 ORDER BY 1",
                Map.of("since", ts(since)))) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("count", r.get("n"));
            v.put("cost", r.get("cost"));
            out.put((String) r.get("day"), v);
        }
        return out;
    }

    /** Prisma groupBy shape: {userId, _count:{_all}, _sum:{cost}} ordered by summed cost desc. */
    public List<Map<String, Object>> topApiUsers(Instant since, int limit) {
        return rows("SELECT \"userId\", count(*) AS \"n\", sum(\"cost\") AS \"cost\" FROM \"ApiUsage\""
                + " WHERE \"timestamp\" >= :since GROUP BY \"userId\" ORDER BY sum(\"cost\") DESC LIMIT :limit",
                Map.of("since", ts(since), "limit", limit)).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", r.get("userId"));
            m.put("_count", Map.of("_all", r.get("n")));
            Map<String, Object> sum = new LinkedHashMap<>();
            sum.put("cost", r.get("cost"));
            m.put("_sum", sum);
            return m;
        }).collect(Collectors.toList());
    }

    public List<Map<String, Object>> apiUsageBetween(Instant from, Instant to) {
        return rows("SELECT \"endpoint\", \"cost\", \"timestamp\" FROM \"ApiUsage\""
                + " WHERE \"timestamp\" >= :a AND \"timestamp\" <= :b ORDER BY \"timestamp\" ASC",
                Map.of("a", ts(from), "b", ts(to)));
    }

    /** Newest ApiUsage rows (all columns); search is matched case-insensitively against endpoint/userAgent. */
    public List<Map<String, Object>> recentApiUsage(String search, int limit) {
        if (search == null || search.isEmpty()) {
            return rows("SELECT " + API_USAGE_COLS + " FROM \"ApiUsage\" ORDER BY \"timestamp\" DESC LIMIT :limit", Map.of("limit", limit));
        }
        return rows("SELECT " + API_USAGE_COLS + " FROM \"ApiUsage\" WHERE \"endpoint\" ILIKE :s OR \"userAgent\" ILIKE :s"
                + " ORDER BY \"timestamp\" DESC LIMIT :limit", Map.of("s", "%" + search + "%", "limit", limit));
    }
}
