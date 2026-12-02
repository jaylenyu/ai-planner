package us.dateplanner.shared.region;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** regions.json 한 레코드 (region.types.ts 의 RegionRecord). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RegionRecord {
    public String code;
    public String name;
    public String shortName;
    /** sido | sigungu | dong | landmark */
    public String type;
    public String sido;
    public String sigungu;
    public String dong;
    public List<String> aliases;
    public Double lat;
    public Double lng;
    /** 지하철역 landmark: 기본주소에서 파싱한 시군구 (e.g. "성동") */
    public String parentRegion;
    /** 지하철역 landmark: 원본 기본주소 */
    public String address;
}
