package us.dateplanner.shared.util;

/** Haversine 거리 계산 (km 단위). backend/src/shared/utils/haversine.ts 포팅. */
public final class Haversine {
    private Haversine() {}

    public static double haversine(double lat1, double lng1, double lat2, double lng2) {
        final double r = 6371;
        double dLat = ((lat2 - lat1) * Math.PI) / 180;
        double dLng = ((lng2 - lng1) * Math.PI) / 180;
        double sinLat = StrictMath.sin(dLat / 2);
        double sinLng = StrictMath.sin(dLng / 2);
        // JS: sin(dLat/2)**2 + cos(a)*cos(b)*sin(dLng/2)**2  (곱셈 결합 순서 보존)
        double a = sinLat * sinLat
                + StrictMath.cos((lat1 * Math.PI) / 180)
                        * StrictMath.cos((lat2 * Math.PI) / 180)
                        * (sinLng * sinLng);
        return r * 2 * StrictMath.atan2(StrictMath.sqrt(a), StrictMath.sqrt(1 - a));
    }
}
