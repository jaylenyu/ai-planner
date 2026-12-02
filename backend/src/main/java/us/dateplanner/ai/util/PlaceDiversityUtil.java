package us.dateplanner.ai.util;

import java.util.List;
import us.dateplanner.shared.util.JsText;

/** place-diversity.util.ts 포팅 (DiversityHistory 는 ai.model 패키지). */
public final class PlaceDiversityUtil {
    private PlaceDiversityUtil() {}

    private static final List<String> CHAIN_BRANDS =
            List.of("스타벅스", "이디야", "투썸", "빽다방", "커피빈", "메가커피", "탐앤탐스", "할리스");

    public static String normalizePlaceKey(String name) {
        return JsText.squashLower(name);
    }

    /** @return 없으면 null */
    public static String getChainBrand(String name) {
        String normalized = normalizePlaceKey(name);
        for (String brand : CHAIN_BRANDS) {
            if (normalized.contains(normalizePlaceKey(brand))) return brand;
        }
        return null;
    }
}
