package com.example.gisgallery.dem.sanchalake.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @author clpz299
 */
@Data
@ConfigurationProperties(prefix = "dem.sanchalake")
public class SanchalakeProperties {
    private double minLon = 104.1833;
    private double minLat = 30.0667;
    private double maxLon = 104.8833;
    private double maxLat = 30.6500;

    private double resolutionMeters = 30.0;
    private String targetCrs = "EPSG:32648";

    private String workDir = "data/dem/sanchalake";

    private String osmPath = "src/main/resources/data/osm/sanchalake.osm";
    private long osmRelationId = 13432L;

    private String demStacBaseUrl = "https://earth-search.aws.element84.com/v1";
    private String demStacCollection = "cop-dem-glo-30";

    private String imageryTileUrl = "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}";
    private int imageryZoom = 12;
    private String imageryFormat = "png";

    private boolean autoPrepareOnStartup = false;
    private boolean autoPrepareFailFast = false;
    private String localGeoTiffPath;
}
