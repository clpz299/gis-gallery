package com.example.gisgallery.dem.stac.api.controller;

import com.example.gisgallery.common.response.RestResult;
import com.example.gisgallery.dem.stac.catalog.Sentinel2AssetCatalog;
import com.example.gisgallery.dem.stac.catalog.StacCollections;
import com.example.gisgallery.dem.stac.infrastructure.StacClient;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacItemCollection;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacSearchRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * @author clpz299
 */
@RestController
@RequestMapping("/api/stac")
@Tag(name = "STAC API", description = "Copernicus Dataspace STAC 查询接口")
public class StacSearchController {

    private final StacClient stacClient;

    public StacSearchController(StacClient stacClient) {
        this.stacClient = stacClient;
    }

    @PostMapping("/search")
    public RestResult<StacItemCollection> search(@RequestBody StacSearchRequest request) {
        return RestResult.success(stacClient.search(request), java.util.List.of("STAC_DOWNLOAD"));
    }

    @GetMapping("/catalog/sentinel2/assets")
    public RestResult<Map<String, Sentinel2AssetCatalog.AssetMeta>> sentinel2Assets() {
        return RestResult.success(Sentinel2AssetCatalog.ASSETS, java.util.List.of("STAC_SEARCH"));
    }

    @GetMapping("/catalog/dem/collections")
    public RestResult<List<String>> demCollections() {
        return RestResult.success(List.of(StacCollections.COP_DEM_GLO_30, StacCollections.COP_DEM_GLO_90), java.util.List.of("STAC_SEARCH"));
    }
}
