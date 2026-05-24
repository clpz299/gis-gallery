package com.example.gisgallery.dem.sanchalake.api.controller;

import com.example.gisgallery.common.response.RestResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.gisgallery.dem.sanchalake.application.service.GridSpecFactory;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeImageryService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeScenarioFactory;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeFlowService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakePollutionService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakePreprocessService;
import com.example.gisgallery.dem.sanchalake.api.dto.SanchalakeStepRequest;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeScenario;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author clpz299
 */
@RestController
@RequestMapping("/api/dem/sanchalake")
@Tag(name = "Sanchalake Water Demo", description = "Three.js 水体建模/流场/污染模拟 Demo（成都三岔湖）")
public class SanchalakeDemoController {

    private final SanchalakeProperties properties;
    private final GridSpecFactory gridSpecFactory;
    private final SanchalakeScenarioFactory scenarioFactory;
    private final SanchalakePreprocessService preprocessService;
    private final SanchalakeFlowService flowService;
    private final SanchalakePollutionService pollutionService;
    private final SanchalakeImageryService imageryService;
    private final ObjectMapper objectMapper;

    public SanchalakeDemoController(
            SanchalakeProperties properties,
            GridSpecFactory gridSpecFactory,
            SanchalakeScenarioFactory scenarioFactory,
            SanchalakePreprocessService preprocessService,
            SanchalakeFlowService flowService,
            SanchalakePollutionService pollutionService,
            SanchalakeImageryService imageryService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.gridSpecFactory = gridSpecFactory;
        this.scenarioFactory = scenarioFactory;
        this.preprocessService = preprocessService;
        this.flowService = flowService;
        this.pollutionService = pollutionService;
        this.imageryService = imageryService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/meta")
    public RestResult<Map<String, Object>> meta() {
        SanchalakeScenario scenario = scenarioFactory.create(properties, null);
        return RestResult.success(metaPayload(scenario), computeActions(scenario.files()));
    }

    @PostMapping("/meta")
    public RestResult<Map<String, Object>> meta(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(metaPayload(scenario), computeActions(scenario.files()));
    }

    private Map<String, Object> metaPayload(SanchalakeScenario scenario) {
        GridSpec grid = scenario.grid();
        String sid = scenario.scenarioId();
        return Map.of(
                "scenarioId", sid,
                "bbox4326", Map.of(
                        "minLon", scenario.bbox4326()[0],
                        "minLat", scenario.bbox4326()[1],
                        "maxLon", scenario.bbox4326()[2],
                        "maxLat", scenario.bbox4326()[3]
                ),
                "grid", Map.of(
                        "crs", grid.getCrs(),
                        "minX", grid.getMinX(),
                        "minY", grid.getMinY(),
                        "maxX", grid.getMaxX(),
                        "maxY", grid.getMaxY(),
                        "cellSize", grid.getCellSize(),
                        "width", grid.getWidth(),
                        "height", grid.getHeight()
                ),
                "assets", Map.of(
                        "demMeta", "/api/dem/sanchalake/assets/dem-meta?scenarioId=" + sid,
                        "heightmap", "/api/dem/sanchalake/assets/heightmap?scenarioId=" + sid,
                        "mask", "/api/dem/sanchalake/assets/mask?scenarioId=" + sid,
                        "flowmapD8", "/api/dem/sanchalake/assets/flowmap?scenarioId=" + sid,
                        "flowmapDinf", "/api/dem/sanchalake/assets/flowmap-dinf?scenarioId=" + sid,
                        "flowmapEnhanced", "/api/dem/sanchalake/assets/flowmap-enhanced?scenarioId=" + sid,
                        "flowDir", "/api/dem/sanchalake/assets/flow-dir?scenarioId=" + sid,
                        "imagery", "/api/dem/sanchalake/assets/imagery?scenarioId=" + sid + "&zoom=" + properties.getImageryZoom(),
                        "imageryMeta", "/api/dem/sanchalake/assets/imagery-meta?scenarioId=" + sid + "&zoom=" + properties.getImageryZoom()
                ),
                "paths", Map.of(
                        "workDir", scenario.root().toAbsolutePath().toString()
                )
        );
    }

    private List<String> computeActions(SanchalakeFiles files) {
        boolean hasStep1 = hasValidStep1(files);
        boolean hasStep2 = Files.exists(files.maskPng());
        boolean hasStep3 = (Files.exists(files.flowmapPng()) && Files.exists(files.flowDirU8())) || Files.exists(files.flowmapDinfPng());
        boolean hasStep4 = Files.exists(files.flowmapEnhancedPng());
        boolean hasImagery = Files.exists(files.imageryMetaJson(properties.getImageryZoom()));

        List<String> actions = new ArrayList<>();
        if (!hasStep1) actions.add("STEP1_HEIGHTMAP");
        if (hasStep1 && !hasStep2) actions.add("STEP2_WATER_MASK");
        if (hasStep1 && hasStep2 && !hasStep3) {
            actions.add("STEP3_FLOW_D8");
            actions.add("STEP3_FLOW_DINF");
        }
        if (hasStep3 && !hasStep4) actions.add("STEP4_FLOW_ENHANCE");
        if (hasStep3) actions.add("STEP6_POLLUTION_RUN");
        if (!hasImagery) actions.add("IMAGERY_DOWNLOAD");
        return actions;
    }

    private boolean hasValidStep1(SanchalakeFiles files) {
        if (!Files.exists(files.demMetaJson()) || !Files.exists(files.demF32()) || !Files.exists(files.heightmapPng())) {
            return false;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> meta = objectMapper.readValue(files.demMetaJson().toFile(), Map.class);
            double min = toDouble(meta.get("elevationMin"));
            double max = toDouble(meta.get("elevationMax"));
            return Double.isFinite(min) && Double.isFinite(max) && max > min && !(Math.abs(min) < 1e-6 && Math.abs(max - 1.0) < 1e-6);
        } catch (Exception e) {
            return false;
        }
    }

    private static double toDouble(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }

    @Operation(summary = "Step1：生成 heightmap（RG 16bit）", description = "输入可选：本地 GeoTIFF 路径；否则尝试通过 STAC 下载 DEM 再处理。")
    @PostMapping("/step1")
    public RestResult<Map<String, Object>> step1(@RequestBody(required = false) SanchalakeStepRequest body) {
        String local = body == null ? null : body.getLocalGeoTiffPath();
        double[] bbox = body == null ? null : body.getBbox();
        Map<String, Object> r = preprocessService.step1GenerateHeightmap(local, bbox);
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(r, computeActions(scenario.files()));
    }

    @Operation(summary = "Step2：生成水域 mask", description = "基于 OSM multipolygon（relation）栅格化到 30m 网格，输出 PNG(Alpha=水域)")
    @PostMapping("/step2")
    public RestResult<Map<String, Object>> step2(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        Map<String, Object> r = preprocessService.step2GenerateWaterMask(bbox);
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(r, computeActions(scenario.files()));
    }

    @PostMapping("/imagery/prepare")
    public RestResult<Map<String, Object>> prepareImagery(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        Integer zoom = body == null ? null : body.getImageryZoom();
        String url = body == null ? null : body.getImageryUrl();
        String format = body == null ? null : body.getImageryFormat();
        Map<String, Object> r = imageryService.prepareImagery(bbox, zoom, url, format);
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(r, computeActions(scenario.files()));
    }

    @Operation(summary = "Step3：计算 D8 流向/flowmap", description = "基于 dem_f32 与 water_mask 计算 D8 流向，并输出 flow_rg.png（RG 编码流向向量）")
    @PostMapping("/step3")
    public RestResult<Map<String, Object>> step3(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        String model = body == null ? null : body.getFlowModel();
        Map<String, Object> r = flowService.step3ComputeFlow(model, bbox);
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(r, computeActions(scenario.files()));
    }

    @Operation(summary = "Step4：手工增强流场", description = "输入入水口/出水口点位（lon/lat），对 flowmap 做局部引导增强并输出 flow_rg_enhanced.png")
    @PostMapping("/step4")
    public RestResult<Map<String, Object>> step4(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        var inlets = body == null || body.getInlets() == null ? java.util.List.<java.util.Map<String, Object>>of() : body.getInlets();
        var outlets = body == null || body.getOutlets() == null ? java.util.List.<java.util.Map<String, Object>>of() : body.getOutlets();
        double sigmaMeters = body == null || body.getSigmaMeters() == null ? 1500.0 : body.getSigmaMeters();
        double weight = body == null || body.getWeight() == null ? 1.0 : body.getWeight();
        double blend = body == null || body.getBlend() == null ? 0.35 : body.getBlend();
        Map<String, Object> r = flowService.step4EnhanceFlow(inlets, outlets, sigmaMeters, weight, blend, bbox);
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        return RestResult.success(r, computeActions(scenario.files()));
    }

    @GetMapping(value = "/assets/dem-meta", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> demMeta(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).demMetaJson();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(bytes);
    }

    @GetMapping(value = "/assets/heightmap", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> heightmap(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).heightmapPng();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping(value = "/assets/mask", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> mask(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).maskPng();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping(value = "/assets/flowmap", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> flowmap(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).flowmapPng();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping(value = "/assets/flowmap-dinf", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> flowmapDinf(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).flowmapDinfPng();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping(value = "/assets/imagery", produces = {MediaType.IMAGE_PNG_VALUE, MediaType.IMAGE_JPEG_VALUE, MediaType.APPLICATION_OCTET_STREAM_VALUE})
    public ResponseEntity<byte[]> imagery(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Integer zoom,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String format
    ) throws Exception {
        int z = zoom == null ? properties.getImageryZoom() : zoom;
        String f = format == null || format.isBlank() ? properties.getImageryFormat() : format;
        SanchalakeFiles files = resolveFiles(scenarioId);
        Path p = switch (f.toLowerCase()) {
            case "tif", "tiff" -> files.imageryTif(z);
            case "jpg", "jpeg" -> files.imageryJpg(z);
            default -> files.imageryPng(z);
        };
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        MediaType mt = switch (f.toLowerCase()) {
            case "tif", "tiff" -> MediaType.APPLICATION_OCTET_STREAM;
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            default -> MediaType.IMAGE_PNG;
        };
        return ResponseEntity.ok().contentType(mt).body(bytes);
    }

    @GetMapping(value = "/assets/imagery-meta", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> imageryMeta(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Integer zoom
    ) throws Exception {
        int z = zoom == null ? properties.getImageryZoom() : zoom;
        Path p = resolveFiles(scenarioId).imageryMetaJson(z);
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(bytes);
    }

    @GetMapping(value = "/assets/flowmap-enhanced", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> flowmapEnhanced(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).flowmapEnhancedPng();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping(value = "/assets/flow-dir", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> flowDir(@org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId) throws Exception {
        Path p = resolveFiles(scenarioId).flowDirU8();
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).body(bytes);
    }

    @Operation(summary = "Step6：运行污染扩散模拟（同步）", description = "返回 simId 与帧数量；帧 PNG 可按需拉取。")
    @PostMapping("/step6/run")
    public RestResult<Map<String, Object>> step6Run(@RequestBody(required = false) SanchalakeStepRequest body) {
        double[] bbox = body == null ? null : body.getBbox();
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        Map<String, Object> req = toPollutionReq(body);
        SanchalakePollutionService.Result r = pollutionService.runSimulation(req, null, bbox);
        return RestResult.success(Map.of(
                "scenarioId", scenario.scenarioId(),
                "simId", r.simId(),
                "frameCount", r.frameCount(),
                "meta", "/api/dem/sanchalake/step6/" + r.simId() + "/meta?scenarioId=" + scenario.scenarioId(),
                "frameUrlTemplate", "/api/dem/sanchalake/step6/" + r.simId() + "/frame/{index}?scenarioId=" + scenario.scenarioId()
        ), computeActions(scenario.files()));
    }

    @Operation(summary = "Step6：运行污染扩散模拟（SSE 流式）", description = "边计算边推送帧事件（frame index + url），便于前端实时播放。")
    @PostMapping(value = "/step6/run-sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter step6RunSse(@RequestBody(required = false) SanchalakeStepRequest body) {
        SseEmitter emitter = new SseEmitter(0L);
        double[] bbox = body == null ? null : body.getBbox();
        SanchalakeScenario scenario = scenarioFactory.create(properties, bbox);
        String sid = scenario.scenarioId();
        Map<String, Object> req = toPollutionReq(body);

        new Thread(() -> {
            try {
                SanchalakePollutionService.Result r = pollutionService.runSimulation(req, (simId, idx, path) -> {
                    Map<String, Object> event = new HashMap<>();
                    event.put("type", "frame");
                    event.put("scenarioId", sid);
                    event.put("simId", simId);
                    event.put("index", idx);
                    event.put("url", "/api/dem/sanchalake/step6/" + simId + "/frame/" + idx + "?scenarioId=" + sid);
                    try {
                        emitter.send(event);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, bbox);
                emitter.send(Map.of(
                        "type", "done",
                        "scenarioId", sid,
                        "simId", r.simId(),
                        "frameCount", r.frameCount(),
                        "meta", "/api/dem/sanchalake/step6/" + r.simId() + "/meta?scenarioId=" + sid
                ));
                emitter.complete();
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        }, "sanchalake-pollution-sim").start();

        return emitter;
    }

    @GetMapping(value = "/step6/{simId}/meta", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> step6Meta(
            @org.springframework.web.bind.annotation.PathVariable String simId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId
    ) throws Exception {
        Path p = resolveScenarioRoot(scenarioId).resolve("sim").resolve(simId).resolve("sim_meta.json");
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(bytes);
    }

    @GetMapping(value = "/step6/{simId}/frame/{index}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> step6Frame(
            @org.springframework.web.bind.annotation.PathVariable String simId,
            @org.springframework.web.bind.annotation.PathVariable int index,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String scenarioId
    ) throws Exception {
        Path p = resolveScenarioRoot(scenarioId).resolve("sim").resolve(simId).resolve(String.format("frame_%04d.png", index));
        if (!Files.exists(p)) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    private SanchalakeFiles resolveFiles(String scenarioId) {
        if (scenarioId == null || scenarioId.isBlank()) {
            return scenarioFactory.create(properties, null).files();
        }
        if (!scenarioId.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("invalid scenarioId");
        }
        return new SanchalakeFiles(resolveScenarioRoot(scenarioId));
    }

    private Path resolveScenarioRoot(String scenarioId) {
        if (scenarioId == null || scenarioId.isBlank()) {
            return scenarioFactory.create(properties, null).root();
        }
        if (!scenarioId.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("invalid scenarioId");
        }
        return Path.of(properties.getWorkDir()).resolve("scenarios").resolve(scenarioId);
    }

    private Map<String, Object> toPollutionReq(SanchalakeStepRequest body) {
        if (body == null) return Map.of();
        Map<String, Object> req = new HashMap<>();
        if (body.getUseEnhancedFlow() != null) req.put("useEnhancedFlow", body.getUseEnhancedFlow());
        if (body.getSteps() != null) req.put("steps", body.getSteps());
        if (body.getDtSeconds() != null) req.put("dtSeconds", body.getDtSeconds());
        if (body.getDiffusion() != null) req.put("diffusion", body.getDiffusion());
        if (body.getDecay() != null) req.put("decay", body.getDecay());
        if (body.getFrameStride() != null) req.put("frameStride", body.getFrameStride());
        if (body.getSources() != null) req.put("sources", body.getSources());
        return req;
    }
}
