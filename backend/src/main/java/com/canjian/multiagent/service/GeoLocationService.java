package com.canjian.multiagent.service;

import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class GeoLocationService {

    public record GeoPreset(
            String key,
            String label,
            String countryCode,
            String countryName,
            String worldMapName,
            String province,
            String chinaMapName,
            String city,
            String regionName,
            double latitude,
            double longitude,
            String defaultJurisdiction
    ) {}

    private final Map<String, GeoPreset> presets = new LinkedHashMap<>();

    public GeoLocationService() {
        register("CN-SH", "中国 · 上海 (华东)", "CN", "中国", "China", "上海市", "上海市", "上海", "华东-上海", 31.2304, 121.4737, "CN");
        register("CN-BJ", "中国 · 北京 (华北)", "CN", "中国", "China", "北京市", "北京市", "北京", "华北-北京", 39.9042, 116.4074, "CN");
        register("CN-SZ", "中国 · 深圳 (华南)", "CN", "中国", "China", "广东省", "广东省", "深圳", "华南-深圳", 22.5431, 114.0579, "CN");
        register("CN-GZ", "中国 · 广州 (华南)", "CN", "中国", "China", "广东省", "广东省", "广州", "华南-广州", 23.1291, 113.2644, "CN");
        register("CN-HZ", "中国 · 杭州 (华东)", "CN", "中国", "China", "浙江省", "浙江省", "杭州", "华东-杭州", 30.2741, 120.1551, "CN");
        register("CN-NJ", "中国 · 南京 (华东)", "CN", "中国", "China", "江苏省", "江苏省", "南京", "华东-南京", 32.0603, 118.7969, "CN");
        register("CN-CD", "中国 · 成都 (西南)", "CN", "中国", "China", "四川省", "四川省", "成都", "西南-成都", 30.5728, 104.0668, "CN");
        register("CN-WH", "中国 · 武汉 (华中)", "CN", "中国", "China", "湖北省", "湖北省", "武汉", "华中-武汉", 30.5928, 114.3055, "CN");
        register("CN-XA", "中国 · 西安 (西北)", "CN", "中国", "China", "陕西省", "陕西省", "西安", "西北-西安", 34.3416, 108.9398, "CN");
        register("CN-CQ", "中国 · 重庆 (西南)", "CN", "中国", "China", "重庆市", "重庆市", "重庆", "西南-重庆", 29.5630, 106.5516, "CN");
        register("CN-XM", "中国 · 厦门 (华东)", "CN", "中国", "China", "福建省", "福建省", "厦门", "华东-厦门", 24.4798, 118.0894, "CN");
        register("CN-QD", "中国 · 青岛 (华东)", "CN", "中国", "China", "山东省", "山东省", "青岛", "华东-青岛", 36.0671, 120.3826, "CN");
        register("CN-TJ", "中国 · 天津 (华北)", "CN", "中国", "China", "天津市", "天津市", "天津", "华北-天津", 39.0842, 117.2009, "CN");
        register("CN-SY", "中国 · 沈阳 (东北)", "CN", "中国", "China", "辽宁省", "辽宁省", "沈阳", "东北-沈阳", 41.8057, 123.4315, "CN");
        register("CN-HK", "中国 · 香港 (港澳台)", "CN", "中国", "China", "香港特别行政区", "香港特别行政区", "香港", "港澳-香港", 22.3193, 114.1694, "CN");
        register("US-EAST", "美国 · 弗吉尼亚 (us-east-1)", "US", "美国", "United States of America", "Virginia", "", "Ashburn", "北美-美东", 39.0438, -77.4874, "US");
        register("US-WEST", "美国 · 加利福尼亚 (us-west-1)", "US", "美国", "United States of America", "California", "", "San Jose", "北美-美西", 37.3382, -121.8863, "US");
        register("EU-DE", "德国 · 法兰克福 (eu-central-1)", "DE", "德国", "Germany", "Hesse", "", "Frankfurt", "欧洲-法兰克福", 50.1109, 8.6821, "EU");
        register("UK-LON", "英国 · 伦敦 (eu-west-2)", "GB", "英国", "United Kingdom", "England", "", "London", "欧洲-伦敦", 51.5074, -0.1278, "UK");
        register("SG-SIN", "新加坡 (ap-southeast-1)", "SG", "新加坡", "Singapore", "Singapore", "", "Singapore", "亚太-新加坡", 1.3521, 103.8198, "SG");
        register("JP-TYO", "日本 · 东京 (ap-northeast-1)", "JP", "日本", "Japan", "Tokyo", "", "Tokyo", "亚太-东京", 35.6762, 139.6503, "JP");
        register("KR-SEL", "韩国 · 首尔 (ap-northeast-2)", "KR", "韩国", "South Korea", "Seoul", "", "Seoul", "亚太-首尔", 37.5665, 126.9780, "KR");
        register("AU-SYD", "澳大利亚 · 悉尼 (ap-southeast-2)", "AU", "澳大利亚", "Australia", "NSW", "", "Sydney", "大洋洲-悉尼", -33.8688, 151.2093, "AU");
        register("IN-BOM", "印度 · 孟买 (ap-south-1)", "IN", "印度", "India", "Maharashtra", "", "Mumbai", "南亚-孟买", 19.0760, 72.8777, "IN");
    }

    private void register(String key, String label, String countryCode, String countryName, String worldMapName,
                          String province, String chinaMapName, String city, String regionName,
                          double lat, double lng, String jurisdiction) {
        presets.put(key, new GeoPreset(key, label, countryCode, countryName, worldMapName,
                province, chinaMapName, city, regionName, lat, lng, jurisdiction));
    }

    public List<GeoPreset> listPresets() {
        return new ArrayList<>(presets.values());
    }

    public GeoPreset resolve(String regionKey, String countryCode, String province, String city, String regionName) {
        if (regionKey != null && presets.containsKey(regionKey.trim().toUpperCase())) {
            return presets.get(regionKey.trim().toUpperCase());
        }
        String joined = String.join(" ",
                regionKey == null ? "" : regionKey,
                province == null ? "" : province,
                city == null ? "" : city,
                regionName == null ? "" : regionName,
                countryCode == null ? "" : countryCode).toLowerCase();

        for (GeoPreset p : presets.values()) {
            if (!p.city().isBlank() && joined.contains(p.city().toLowerCase())) return p;
            if (!p.province().isBlank() && joined.contains(p.province().replace("省", "").replace("市", "").toLowerCase())) return p;
            if (!p.regionName().isBlank() && joined.contains(p.regionName().toLowerCase())) return p;
        }
        if (joined.contains("us-east") || joined.contains("usa") || joined.contains("us")) return presets.get("US-EAST");
        if (joined.contains("eu") || joined.contains("germany") || joined.contains("frankfurt")) return presets.get("EU-DE");
        if (joined.contains("uk") || joined.contains("london")) return presets.get("UK-LON");
        if (joined.contains("singapore") || joined.contains("sg")) return presets.get("SG-SIN");
        if (joined.contains("japan") || joined.contains("tokyo") || joined.contains("jp")) return presets.get("JP-TYO");
        if (joined.contains("korea") || joined.contains("seoul") || joined.contains("kr")) return presets.get("KR-SEL");
        return presets.get("CN-SH");
    }

    public String toWorldMapCountryName(String countryCode, String countryName) {
        if (countryCode != null) {
            return switch (countryCode.toUpperCase()) {
                case "CN" -> "China";
                case "US" -> "United States of America";
                case "DE" -> "Germany";
                case "GB", "UK" -> "United Kingdom";
                case "SG" -> "Singapore";
                case "JP" -> "Japan";
                case "KR" -> "South Korea";
                case "AU" -> "Australia";
                case "IN" -> "India";
                default -> countryName != null ? countryName : countryCode;
            };
        }
        return countryName != null ? countryName : "China";
    }
}
