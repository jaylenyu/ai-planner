package us.dateplanner.ai.model;

/** place.interface.ts 의 PlaceResult. source: naver | kakao | ai (nullable). */
public class PlaceResult {
    public String name;
    public double lat;
    public double lng;
    public String category;
    public String address;
    public String link;
    public String source;
    public Double score;

    public PlaceResult() {}

    public PlaceResult(String name, double lat, double lng, String category, String address, String source) {
        this.name = name;
        this.lat = lat;
        this.lng = lng;
        this.category = category;
        this.address = address;
        this.source = source;
    }

    /** JS 의 {...place} 얕은 복사 */
    public PlaceResult(PlaceResult o) {
        this.name = o.name;
        this.lat = o.lat;
        this.lng = o.lng;
        this.category = o.category;
        this.address = o.address;
        this.link = o.link;
        this.source = o.source;
        this.score = o.score;
    }
}
