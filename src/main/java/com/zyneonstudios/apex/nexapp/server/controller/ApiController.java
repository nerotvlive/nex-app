package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.utils.Json;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;

/**
 * Root of the local NEX App API. Serves the application status and the JSON error format shared by all
 * controllers.
 */
@RestController
@RequestMapping("/api")
public class ApiController {

    /**
     * @return the application, system and version status
     */
    @GetMapping({"/status", "/state", "/status/", "/state/", "/", ""})
    public Map<String, Object> getStatus() {
        NEXApp app = Main.getNEXApp();
        return Map.of(
                "service", "NEX App API by Zyneon Apex, a Zyneon Studios Division",
                "status", "online",
                "dev", Main.isDev(),
                "system", Map.of(
                        "os", Map.of(
                                "name", System.getProperty("os.name"),
                                "version", System.getProperty("os.version"),
                                "arch", System.getProperty("os.arch")
                        )
                ),
                "version", Map.of(
                        "number", app.getVersion(),
                        "build", app.getVersionBuild(),
                        "latest", app.getVersionLatest(),
                        "name", app.getVersionName(),
                        "type", app.getVersionType(),
                        "update", app.isUpdateAvailable()
                ),
                "scheme", "2026.11"
        );
    }

    /**
     * Answers every unknown API path.
     *
     * @param request the request
     * @return a 404 error object
     */
    @GetMapping("**")
    public ObjectNode getNotFound(HttpServletRequest request) {
        return error("404", "Not found...", request);
    }

    /**
     * Creates an API error object.
     *
     * @param errorId      the error id, usually the HTTP status
     * @param errorMessage a human readable message
     * @return the error object
     */
    public static ObjectNode error(String errorId, String errorMessage) {
        return Json.object()
                .put("status", "error")
                .put("errorId", errorId)
                .put("errorMessage", errorMessage);
    }

    /**
     * Creates an API error object that also contains the requested path.
     *
     * @param errorId      the error id, usually the HTTP status
     * @param errorMessage a human readable message
     * @param request      the failed request
     * @return the error object
     */
    public static ObjectNode error(String errorId, String errorMessage, HttpServletRequest request) {
        return error(errorId, errorMessage)
                .put("queryString", request.getQueryString())
                .put("absolutePath", request.getServletPath());
    }
}
