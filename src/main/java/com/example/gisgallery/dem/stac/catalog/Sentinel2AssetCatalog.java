package com.example.gisgallery.dem.stac.catalog;

import java.util.Map;

/**
 * @author clpz299
 */
public class Sentinel2AssetCatalog {

    public static final Map<String, AssetMeta> ASSETS = Map.of(
            "B04", new AssetMeta("红光波段", "用于植被指数计算、地表反射率分析"),
            "B03", new AssetMeta("绿光波段", "用于植被健康监测、水体识别"),
            "B02", new AssetMeta("蓝光波段", "用于大气校正、气溶胶分析"),
            "B08", new AssetMeta("近红外波段", "核心用于NDVI等植被指数计算"),
            "visual", new AssetMeta("RGB合成影像", "用于前端可视化展示、快速浏览"),
            "SCL", new AssetMeta("场景分类掩码", "用于云、雪、阴影等无效像元过滤")
    );

    private Sentinel2AssetCatalog() {
    }

    public record AssetMeta(String zhName, String usage) {
    }
}

