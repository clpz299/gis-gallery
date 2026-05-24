package com.example.gisgallery.dem.stac.cdse.api.controller;

import com.example.gisgallery.common.response.RestResult;
import com.example.gisgallery.dem.stac.cdse.api.dto.CdseLoginRequest;
import com.example.gisgallery.dem.stac.cdse.infrastructure.CdseTokenService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * @author clpz299
 */
@RestController
@RequestMapping("/api/cdse")
@Tag(name = "CDSE Auth", description = "Copernicus Dataspace 交互式认证（凭据仅内存保存）")
public class CdseAuthController {

    private final CdseTokenService tokenService;

    public CdseAuthController(CdseTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public RestResult<Map<String, Object>> login(@RequestBody CdseLoginRequest request) {
        tokenService.login(request.getUsername(), request.getPassword());
        return RestResult.success(
                Map.of("loggedIn", tokenService.isLoggedIn()),
                java.util.List.of("STAC_SEARCH", "SANCHALAKE_STEP1")
        );
    }

    @PostMapping("/logout")
    public RestResult<Map<String, Object>> logout() {
        tokenService.logout();
        return RestResult.success(Map.of("loggedIn", false), java.util.List.of("CDSE_LOGIN"));
    }

    @GetMapping("/status")
    public RestResult<Map<String, Object>> status() {
        boolean ok = tokenService.isLoggedIn();
        return RestResult.success(Map.of("loggedIn", ok), ok ? java.util.List.of("STAC_SEARCH", "SANCHALAKE_STEP1") : java.util.List.of("CDSE_LOGIN"));
    }
}
