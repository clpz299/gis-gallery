package com.example.gisgallery.dem.stac.cdse;

import com.example.gisgallery.dem.stac.cdse.api.controller.CdseAuthController;
import com.example.gisgallery.dem.stac.cdse.infrastructure.CdseTokenService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CdseAuthController.class)
class CdseAuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CdseTokenService tokenService;

    @Test
    void status_returns_logged_in_flag() throws Exception {
        Mockito.when(tokenService.isLoggedIn()).thenReturn(false);
        mockMvc.perform(get("/api/cdse/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.loggedIn").value(false));
    }

    @Test
    void login_calls_service() throws Exception {
        Mockito.doNothing().when(tokenService).login(Mockito.anyString(), Mockito.anyString());
        Mockito.when(tokenService.isLoggedIn()).thenReturn(true);

        mockMvc.perform(post("/api/cdse/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"u\",\"password\":\"p\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.loggedIn").value(true));
    }
}

