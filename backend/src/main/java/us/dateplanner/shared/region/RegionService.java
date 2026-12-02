package us.dateplanner.shared.region;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import us.dateplanner.shared.util.JsText;

/**
 * region.service.ts 의 스캔/resolve 로직. regions.json 은 InputStream 으로 주입한다
 * (파일/클래스패스 탐색은 호출 측 책임).
 */
public class RegionService {

    // 위치 조사/어미 — 한글 청크 끝에서 제거해 지역명 원형을 복원 (JS의 $ 는 문자열 끝 → Java \z)
    private static final Pattern TRAILING_PARTICLE_RE = Pattern.compile(
            "(?:에서|에|으로|로|부터|까지|은|는|이|가|도|만|씩|마저|조차|이라도|라도|이나|나|뿐|밖에|께서|께|와|과|랑|하고|쯤|정도|근처|주변|부근|일대|쪽|요)+\\z");

    private static final Pattern HANGUL_CHUNK = Pattern.compile("[가-힣]+");
    private static final Pattern HANGUL_TOKEN_2_10 = Pattern.compile("[가-힣]{2,10}");

    // type 우선순위: landmark(4) > dong(3) > sigungu(2) > sido(1)
    private static final Map<String, Integer> TYPE_PRIORITY =
            Map.of("landmark", 4, "dong", 3, "sigungu", 2, "sido", 1);

    private final Map<String, RegionRecord> canonicalMap = new ConcurrentHashMap<>();
    private final Map<String, RegionRecord> aliasMap = new ConcurrentHashMap<>();

    public record ScanMatch(String token, RegionRecord region) {}

    /**
     * RegionService.onModuleInit() 에 해당. 스트림은 호출자가 닫는다.
     * 메모리: 레코드를 하나씩 스트리밍하며 반복되는 문자열(시도/시군구/타입/alias)을 하나로 합친다.
     * (alias 16.5만 개 중 고유값은 약 2.1만 개 — 통째 매핑 대비 보유 힙 약 절반, 로드 피크도 레코드 1건)
     */
    public RegionService(InputStream regionsJson) {
        try {
            ObjectMapper mapper =
                    new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            Map<String, String> pool = new HashMap<>();
            try (JsonParser parser = mapper.getFactory().createParser(regionsJson)) {
                if (parser.nextToken() != JsonToken.START_OBJECT) {
                    throw new IOException("regions.json: 최상위가 객체가 아닙니다");
                }
                boolean found = false;
                while (parser.nextToken() == JsonToken.FIELD_NAME) {
                    String field = parser.currentName();
                    JsonToken value = parser.nextToken();
                    if (!"regions".equals(field) || value != JsonToken.START_ARRAY) {
                        parser.skipChildren();
                        continue;
                    }
                    found = true;
                    while (parser.nextToken() == JsonToken.START_OBJECT) {
                        add(mapper.readValue(parser, RegionRecord.class), pool);
                    }
                }
                if (!found) {
                    throw new IOException("regions.json: regions 배열이 없습니다");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("regions.json 로드 실패", e);
        }
    }

    private void add(RegionRecord region, Map<String, String> pool) {
        region.code = intern(region.code, pool);
        region.name = intern(region.name, pool);
        region.shortName = intern(region.shortName, pool);
        region.type = intern(region.type, pool);
        region.sido = intern(region.sido, pool);
        region.sigungu = intern(region.sigungu, pool);
        region.dong = intern(region.dong, pool);
        region.parentRegion = intern(region.parentRegion, pool);
        if (region.aliases != null) {
            region.aliases.replaceAll(a -> intern(a, pool));
        }
        canonicalMap.put(region.shortName, region);
        aliasMap.put(region.shortName, region);
        aliasMap.put(region.name, region);
        for (String alias : region.aliases) {
            aliasMap.put(alias, region);
        }
    }

    private static String intern(String s, Map<String, String> pool) {
        if (s == null) return null;
        String prev = pool.putIfAbsent(s, s);
        return prev != null ? prev : s;
    }

    private static String stripParticles(String s) {
        String prev = "";
        while (!prev.equals(s) && !s.isEmpty()) {
            prev = s;
            s = JsText.trim(TRAILING_PARTICLE_RE.matcher(s).replaceFirst(""));
        }
        return s;
    }

    /** @return 없으면 null */
    public RegionRecord getRegion(String input) {
        if (input == null || input.isEmpty()) return null;
        String key = JsText.trim(input);
        return aliasMap.get(key);
    }

    /** @return 없으면 null */
    public String normalize(String input) {
        RegionRecord region = getRegion(input);
        return region == null ? null : region.shortName;
    }

    public boolean isValid(String input) {
        return normalize(input) != null;
    }

    /** 런타임 alias 추가 (alias 자동 학습). canonical 이 없으면 무시. */
    public void addDynamicAlias(String token, String canonical) {
        RegionRecord region = canonicalMap.get(canonical);
        if (region == null) return;
        aliasMap.putIfAbsent(token, region);
    }

    /**
     * 텍스트에서 aliasMap 에 매칭되는 모든 지역 토큰을 스캔. 동일 region code 중복은 제거(첫 매칭 유지).
     * 1) 한글 청크 추출 2) 조사 제거 후 lookup 3) 실패 시 부분 문자열(최장 우선) 재시도.
     */
    public List<ScanMatch> scanAll(String text) {
        List<ScanMatch> results = new ArrayList<>();
        if (text == null || text.isEmpty()) return results;

        Set<String> seenCode = new HashSet<>();
        Matcher chunkMatcher = HANGUL_CHUNK.matcher(text);
        while (chunkMatcher.find()) {
            String chunk = chunkMatcher.group();
            String stripped = stripParticles(chunk);

            List<String> candidates =
                    stripped.equals(chunk) ? List.of(chunk) : List.of(stripped, chunk);

            boolean matched = false;
            for (String candidate : candidates) {
                if (candidate.length() < 2) continue;
                RegionRecord region = aliasMap.get(candidate);
                if (region != null && !seenCode.contains(region.code)) {
                    seenCode.add(region.code);
                    results.add(new ScanMatch(candidate, region));
                    matched = true;
                    break;
                }
            }

            if (!matched) {
                outer:
                for (int len = Math.min(chunk.length() - 1, 8); len >= 2; len--) {
                    for (int start = 0; start + len <= chunk.length(); start++) {
                        String sub = chunk.substring(start, start + len);
                        RegionRecord region = aliasMap.get(sub);
                        if (region != null && !seenCode.contains(region.code)) {
                            seenCode.add(region.code);
                            results.add(new ScanMatch(sub, region));
                            break outer;
                        }
                    }
                }
            }
        }
        return results;
    }

    /**
     * 가장 구체적인 지역명. landmark > dong > sigungu > sido, 같은 타입이면 토큰이 긴 쪽 우선.
     * dong → 매칭 토큰, 그 외 → shortName.
     *
     * @return 없으면 null
     */
    public String resolveBest(String text) {
        List<ScanMatch> matches = scanAll(text);
        if (matches.isEmpty()) return null;

        matches.sort((a, b) -> {
            int pa = TYPE_PRIORITY.getOrDefault(a.region().type, 0);
            int pb = TYPE_PRIORITY.getOrDefault(b.region().type, 0);
            if (pa != pb) return pb - pa;
            return b.token().length() - a.token().length();
        });

        ScanMatch best = matches.get(0);
        if ("dong".equals(best.region().type)) {
            return best.token();
        }
        return best.region().shortName;
    }

    /** @deprecated use scanAll + resolveBest */
    @Deprecated
    public List<String> extractCandidates(String text) {
        List<String> results = new ArrayList<>();
        if (text == null || text.isEmpty()) return results;
        Set<String> seen = new HashSet<>();
        Matcher m = HANGUL_TOKEN_2_10.matcher(text);
        while (m.find()) {
            RegionRecord region = getRegion(m.group());
            if (region != null && seen.add(region.shortName)) {
                results.add(region.shortName);
            }
        }
        return results;
    }
}
