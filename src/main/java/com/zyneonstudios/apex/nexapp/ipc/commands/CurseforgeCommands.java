package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The CurseForge commands {@code curseforge.search}, {@code curseforge.categories} and {@code curseforge.versions}. The
 * app calls the CurseForge API itself, so the API key never reaches the page, see {@link CurseforgeApi}. A build
 * without an API key answers with status {@code 503}, so the page can switch the source off.
 */
public final class CurseforgeCommands {

    /** The logger of the CurseForge integration. */
    private static final Logger LOGGER = Logger.get("CurseForge");

    /** The API key of the build, empty without one. */
    private static volatile String apiKey = "";

    /** The client of the CurseForge API. */
    private static final CurseforgeApi API = new CurseforgeApi(CurseforgeApi.DEFAULT_URL, () -> apiKey);

    /** Not instantiable. */
    private CurseforgeCommands() {
    }

    /**
     * @return the client of the CurseForge API with the key of this build, for other parts of the app
     */
    public static CurseforgeApi api() {
        return API;
    }

    /**
     * Sets the API key used for requests.
     *
     * @param key the key, {@code null} for none
     */
    public static void setApiKey(String key) {
        if (key == null) {
            apiKey = "";
        } else {
            apiKey = key;
        }
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("curseforge.search", CurseforgeCommands::search);
        router.register("curseforge.project", CurseforgeCommands::project);
        router.register("curseforge.files", CurseforgeCommands::files);
        router.register("curseforge.mods", CurseforgeCommands::mods);
        router.register("curseforge.categories", CurseforgeCommands::categories);
        router.register("curseforge.versions", _ -> versions());
    }

    /**
     * Searches projects.
     *
     * @param request the payload may contain {@code searchFilter}, {@code classId}, {@code categoryIds},
     *                {@code gameVersions}, {@code modLoaders} (all lists), {@code sortField}, {@code descending},
     *                {@code index} and {@code pageSize}, see {@link CurseforgeApi.Search}
     * @return {@code data}: the projects, {@code pagination}: where the page is and how many projects match
     * @throws IpcException with status {@code 400} for an invalid value, {@code 503} without an API key and
     *                      {@code 502} if the request failed
     */
    private static Object search(IpcRequest request) {
        CurseforgeApi.Search search;
        try {
            Integer classId = request.field("classId") == null ? null : request.requireInteger("classId");
            Integer sortField = request.field("sortField") == null ? null : request.requireInteger("sortField");
            search = new CurseforgeApi.Search(request.string("searchFilter"), classId, integers(request, "categoryIds"),
                    strings(request, "gameVersions"), integers(request, "modLoaders"), sortField,
                    request.bool("descending", true), request.integer("index", 0), request.integer("pageSize", 24));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
        return call(() -> API.search(search));
    }

    /**
     * @param request the payload contains the {@code id} of the project
     * @return the project with its description, see {@link CurseforgeApi#project(long)}
     * @throws IpcException with status {@code 400} for an invalid id, {@code 503} without an API key and {@code 502} if
     *                      the request failed
     */
    private static Object project(IpcRequest request) {
        int id = request.requireInteger("id");
        if (id <= 0) {
            throw IpcException.badRequest("Invalid id");
        }
        return call(() -> API.project(id));
    }

    /**
     * @param request the payload contains the {@code id} of the project and the {@code index} of the first file
     * @return one page of files, see {@link CurseforgeApi#files(long, int)}
     * @throws IpcException with status {@code 400} for an invalid id or index, {@code 503} without an API key and
     *                      {@code 502} if the request failed
     */
    private static Object files(IpcRequest request) {
        int id = request.requireInteger("id");
        int index = request.integer("index", 0);
        if (id <= 0 || index < 0 || index + CurseforgeApi.MAX_PAGE_SIZE > CurseforgeApi.MAX_RESULT_WINDOW) {
            throw IpcException.badRequest("Invalid id or index");
        }
        return call(() -> API.files(id, index));
    }

    /**
     * @param request the payload contains {@code ids}, at most {@link CurseforgeApi#MAX_LIST_SIZE} project ids
     * @return the projects with {@code id}, {@code name}, {@code slug}, {@code summary}, {@code logo} (a URL, empty if
     * there is none) and {@code classId}, in any order
     * @throws IpcException with status {@code 400} for invalid ids, {@code 503} without an API key and {@code 502} if the
     *                      request failed
     */
    private static Object mods(IpcRequest request) {
        List<Long> ids = new ArrayList<>();
        try {
            for (int id : integers(request, "ids")) {
                if (id <= 0) {
                    throw IpcException.badRequest("Invalid id");
                }
                ids.add((long) id);
            }
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
        if (ids.isEmpty() || ids.size() > CurseforgeApi.MAX_LIST_SIZE) {
            throw IpcException.badRequest("Between 1 and " + CurseforgeApi.MAX_LIST_SIZE + " ids are allowed");
        }
        return call(() -> {
            ArrayNode projects = Json.array();
            for (JsonNode mod : API.mods(ids)) {
                ObjectNode project = projects.addObject();
                project.put("id", mod.path("id").asLong());
                project.put("name", mod.path("name").asString(""));
                project.put("slug", mod.path("slug").asString(""));
                project.put("summary", mod.path("summary").asString(""));
                project.put("logo", mod.path("logo").path("thumbnailUrl").asString(""));
                project.put("classId", mod.path("classId").asInt());
            }
            return projects;
        });
    }

    /**
     * @param request the payload contains {@code classId}
     * @return the categories of the kind of project
     * @throws IpcException with status {@code 400} for an invalid class, {@code 503} without an API key and
     *                      {@code 502} if the request failed
     */
    private static Object categories(IpcRequest request) {
        int classId = request.requireInteger("classId");
        if (classId <= 0) {
            throw IpcException.badRequest("Invalid classId");
        }
        return call(() -> API.categories(classId));
    }

    /**
     * @return the Minecraft versions
     * @throws IpcException with status {@code 503} without an API key and {@code 502} if the request failed
     */
    private static Object versions() {
        return call(API::versions);
    }

    /** A call of the API. */
    @FunctionalInterface
    private interface ApiCall {

        /**
         * @return the answer
         * @throws IOException          if the request failed
         * @throws InterruptedException if the thread is interrupted while it waits
         */
        Object run() throws IOException, InterruptedException;
    }

    /**
     * Runs a call and turns its failures into errors of the command.
     *
     * @param call the call
     * @return its answer
     * @throws IpcException with status {@code 503} without an API key and {@code 502} otherwise
     */
    private static Object call(ApiCall call) {
        try {
            return call.run();
        } catch (CurseforgeApi.CurseforgeException e) {
            if (e.status() == 401 && apiKey.isBlank()) {
                throw IpcException.unavailable("CurseForge is not available in this build");
            }
            LOGGER.warn("CurseForge request failed: " + e.getMessage());
            throw new IpcException(502, "CurseForge request failed");
        } catch (IOException e) {
            LOGGER.warn("CurseForge request failed: " + e.getMessage());
            throw new IpcException(502, "CurseForge request failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IpcException(502, "CurseForge request interrupted");
        }
    }

    /**
     * @param request the request
     * @param name    the name of a list field of the payload
     * @return the numbers of the list, empty if it is missing
     * @throws IllegalArgumentException if the field isn't a list of numbers
     */
    private static List<Integer> integers(IpcRequest request, String name) {
        List<Integer> values = new ArrayList<>();
        for (JsonNode value : list(request, name)) {
            if (!value.isIntegralNumber()) {
                throw new IllegalArgumentException(name + " has to be a list of numbers");
            }
            values.add(value.asInt());
        }
        return values;
    }

    /**
     * @param request the request
     * @param name    the name of a list field of the payload
     * @return the texts of the list, empty if it is missing
     * @throws IllegalArgumentException if the field isn't a list of texts
     */
    private static List<String> strings(IpcRequest request, String name) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : list(request, name)) {
            if (!value.isString() || value.asString().isBlank() || value.asString().length() > CurseforgeApi.MAX_SEARCH_LENGTH) {
                throw new IllegalArgumentException(name + " has to be a list of texts");
            }
            values.add(value.asString());
        }
        return values;
    }

    /**
     * @param request the request
     * @param name    the name of a field of the payload
     * @return the field, an empty list if it is missing
     * @throws IllegalArgumentException if the field isn't a list
     */
    private static JsonNode list(IpcRequest request, String name) {
        JsonNode field = request.field(name);
        if (field == null) {
            return Json.array();
        }
        if (!field.isArray()) {
            throw new IllegalArgumentException(name + " has to be a list");
        }
        return field;
    }
}
