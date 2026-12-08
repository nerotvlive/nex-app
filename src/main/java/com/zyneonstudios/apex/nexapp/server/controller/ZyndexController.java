package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.Zyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.MemoryZyndex;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** Serves the registered Zyndexes (indexes of instances and resources). Work in progress. */
@RestController
@RequestMapping({"/api/zyndex", "/api/index", "/api/zyndexes", "/api/indexes"})
public class ZyndexController {

    /** Registry diagnostics. */
    private static final Logger LOGGER = Logger.get("Zyndex");

    /** Matches a single ID or slug under any supported API prefix. */
    private static final Pattern INDEX_PATH = Pattern.compile("/api/(?:zyndex(?:es)?|index(?:es)?)/([^/]+)/*");

    /** Registered indexes keyed by both ID and slug. */
    private static final HashMap<String, Zyndex> indexes = new HashMap<>();

    /** Registers the main Zyndex of NEX App. */
    public ZyndexController() {
        MemoryZyndex main = new MemoryZyndex();
        main.slug("main");
        main.id("0");
        main.title("NEX App " + main.slug() + " Zyndex (" + main.id() + ")");
        main.version(Main.getNEXApp().getVersionBuild());
        main.owner("NEX App " + Main.getNEXApp().getVersion());
        addIndex(main);
    }

    /** {@return all registered Zyndexes} */
    @GetMapping({"", "/"})
    public ObjectNode getZyndex() {
        Collection<Zyndex> registered;
        synchronized (indexes) {
            registered = new LinkedHashSet<>(indexes.values());
        }
        ObjectNode response = Json.object();
        ArrayNode entries = response.putArray("indexes");
        for (Zyndex index : registered) entries.add(index.json());
        return response;
    }

    /**
     * Resolves a registered index by ID or slug.
     * @param request the request, the path after the API prefix is the Zyndex id or slug
     * @return the Zyndex or a 404 error
     */
    @GetMapping("**")
    public JsonNode getZyndexById(HttpServletRequest request) {
        Matcher match = INDEX_PATH.matcher(request.getServletPath());
        if (!match.matches()) return Json.array();
        String identifier = match.group(1);
        Zyndex index = getIndex(identifier);
        if (!identifier.isBlank() && index != null) return index.json();
        return ApiController.error("404", "Zyndex with identifier " + identifier + " not found...", request)
                .put("relativePath", identifier);
    }

    /**
     * Fetches a remote index definition.
     * @param url the URL of a JSON object
     * @return the object or {@code null} if it couldn't be loaded
     */
    public static ObjectNode fetchJsonObject(String url) {
        return Http.getJson(url);
    }

    /**
     * Direct access to the live registry requires synchronization on the returned map.
     * @return the registered indexes by ID and slug
     */
    public static HashMap<String, Zyndex> getIndexes() {
        return indexes;
    }

    /**
     * Replaces all indexes.
     *
     * @param indexes the new indexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(HashMap<String, Zyndex> indexes) {
        synchronized (ZyndexController.indexes) {
            return setIndexes(new LinkedHashSet<>(indexes.values()));
        }
    }

    /**
     * Replaces all indexes.
     *
     * @param indexes the new indexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(Zyndex... indexes) {
        return indexes != null && setIndexes(Arrays.asList(indexes));
    }

    /**
     * Replaces all indexes.
     *
     * @param indexes the new indexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(Collection<Zyndex> indexes) {
        synchronized (ZyndexController.indexes) {
            HashMap<String, Zyndex> replacement = new HashMap<>();
            boolean success = true;
            for (Zyndex index : indexes) {
                if (!register(replacement, index)) success = false;
            }
            ZyndexController.indexes.clear();
            ZyndexController.indexes.putAll(replacement);
            return success;
        }
    }

    /**
     * Finds a registered index by either lookup key.
     * @param identifier the ID or slug
     * @return the Zyndex or {@code null}
     */
    public static Zyndex getIndex(String identifier) {
        synchronized (indexes) {
            return indexes.get(identifier);
        }
    }

    /**
     * Registers an index under both its ID and its slug.
     * @param index the Zyndex
     * @return {@code false} if its id or slug is already taken
     */
    public static boolean addIndex(Zyndex index) {
        synchronized (indexes) {
            return register(indexes, index);
        }
    }

    /** Registers both aliases together if neither belongs to another index. */
    private static boolean register(HashMap<String, Zyndex> registry, Zyndex index) {
        if (index == null) return false;
        String id = index.id();
        String slug = index.slug();
        if (registry.containsKey(id) || registry.containsKey(slug)) {
            LOGGER.warn("Index ID or slug already registered: {} ({})", id, slug);
            return false;
        }
        registry.put(id, index);
        registry.put(slug, index);
        return true;
    }

    /**
     * Removes the index and all its registered aliases.
     * @param identifier the ID or slug
     * @return {@code true} if a Zyndex was removed
     */
    public static boolean removeIndex(String identifier) {
        synchronized (indexes) {
            return removeIndex(indexes.get(identifier));
        }
    }

    /**
     * Removes every alias that refers to the given index.
     * @param index the Zyndex
     * @return {@code true} if it was removed
     */
    public static boolean removeIndex(Zyndex index) {
        if (index == null) return false;
        synchronized (indexes) {
            return indexes.values().removeIf(index::equals);
        }
    }
}