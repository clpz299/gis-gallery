package com.example.gisgallery.dem.stac;

import com.example.gisgallery.dem.stac.catalog.Sentinel2AssetCatalog;
import com.example.gisgallery.dem.stac.catalog.StacCollections;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class StacCatalogTest {

    @Test
    void sentinel2_assets_are_present() {
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("B04"));
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("B03"));
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("B02"));
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("B08"));
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("visual"));
        Assertions.assertTrue(Sentinel2AssetCatalog.ASSETS.containsKey("SCL"));
    }

    @Test
    void dem_collections_are_configured() {
        Assertions.assertEquals("cop-dem-glo-30", StacCollections.COP_DEM_GLO_30);
        Assertions.assertEquals("cop-dem-glo-90", StacCollections.COP_DEM_GLO_90);
    }
}

