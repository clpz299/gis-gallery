package com.example.gisgallery.dem.sanchalake.boot;

import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeFlowService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakePreprocessService;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

/**
 * @author clpz299
 */
@Component
public class SanchalakeAutoPrepareRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SanchalakeAutoPrepareRunner.class);

    private final SanchalakeProperties properties;
    private final SanchalakePreprocessService preprocessService;
    private final SanchalakeFlowService flowService;

    public SanchalakeAutoPrepareRunner(
            SanchalakeProperties properties,
            SanchalakePreprocessService preprocessService,
            SanchalakeFlowService flowService
    ) {
        this.properties = properties;
        this.preprocessService = preprocessService;
        this.flowService = flowService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isAutoPrepareOnStartup()) {
            return;
        }

        Instant start = Instant.now();
        SanchalakeFiles files = new SanchalakeFiles(Path.of(properties.getWorkDir()));
        try {
            log.info("[sanchalake] auto prepare start workDir={}", files.root().toAbsolutePath());

            preprocessService.step1GenerateHeightmap(properties.getLocalGeoTiffPath());
            preprocessService.step2GenerateWaterMask();
            flowService.step3ComputeD8Flow();

            Duration took = Duration.between(start, Instant.now());
            log.info("[sanchalake] auto prepare done tookMs={} outputs={}",
                    took.toMillis(),
                    String.join(",",
                            files.demMetaJson().toString(),
                            files.heightmapPng().toString(),
                            files.maskPng().toString(),
                            files.flowmapPng().toString()
                    ));
        } catch (Exception e) {
            Duration took = Duration.between(start, Instant.now());
            if (properties.isAutoPrepareFailFast()) {
                throw e;
            }
            log.warn("[sanchalake] auto prepare failed tookMs={} err={}", took.toMillis(), e.getMessage());
        }
    }
}

