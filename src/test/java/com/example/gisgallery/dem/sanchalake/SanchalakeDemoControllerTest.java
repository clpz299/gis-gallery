package com.example.gisgallery.dem.sanchalake;

import com.example.gisgallery.dem.sanchalake.api.controller.SanchalakeDemoController;
import com.example.gisgallery.dem.sanchalake.application.service.GridSpecFactory;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeImageryService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeFlowService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakePollutionService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakePreprocessService;
import com.example.gisgallery.dem.sanchalake.application.service.SanchalakeScenarioFactory;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeScenario;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SanchalakeDemoController.class)
class SanchalakeDemoControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SanchalakeProperties properties;

    @MockBean
    private GridSpecFactory gridSpecFactory;

    @MockBean
    private SanchalakeScenarioFactory scenarioFactory;

    @MockBean
    private SanchalakePreprocessService preprocessService;

    @MockBean
    private SanchalakeFlowService flowService;

    @MockBean
    private SanchalakePollutionService pollutionService;

    @MockBean
    private SanchalakeImageryService imageryService;

    @Test
    void meta_returns_rest_result() throws Exception {
        Mockito.when(properties.getWorkDir()).thenReturn("data/dem/sanchalake");
        GridSpec grid = new GridSpec("EPSG:32648", 0, 0, 30, 30, 30, 1, 1);
        SanchalakeFiles files = new SanchalakeFiles(java.nio.file.Path.of("data/dem/sanchalake/scenarios/bbox_test"));
        SanchalakeScenario sc = new SanchalakeScenario("bbox_test", new double[]{104.25, 30.38, 104.48, 30.58}, grid, files.root(), files);
        Mockito.when(scenarioFactory.create(Mockito.eq(properties), Mockito.isNull())).thenReturn(sc);

        mockMvc.perform(get("/api/dem/sanchalake/meta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.bbox4326.minLon").value(104.25))
                .andExpect(jsonPath("$.data.grid.crs").value("EPSG:32648"));
    }

    @Test
    void step3_calls_service() throws Exception {
        Mockito.when(flowService.step3ComputeFlow(Mockito.any(), Mockito.any())).thenReturn(Map.of("ok", true));
        Mockito.when(properties.getWorkDir()).thenReturn("data/dem/sanchalake");
        GridSpec grid = new GridSpec("EPSG:32648", 0, 0, 30, 30, 30, 1, 1);
        SanchalakeFiles files = new SanchalakeFiles(java.nio.file.Path.of("data/dem/sanchalake/scenarios/bbox_test"));
        SanchalakeScenario sc = new SanchalakeScenario("bbox_test", new double[]{104.25, 30.38, 104.48, 30.58}, grid, files.root(), files);
        Mockito.when(scenarioFactory.create(Mockito.eq(properties), Mockito.any())).thenReturn(sc);

        mockMvc.perform(post("/api/dem/sanchalake/step3").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.ok").value(true));
    }
}
