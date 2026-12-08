package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.Zyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.MemoryZyndex;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;

/**
 * The registry of the content indexes (Zyndexes) and its commands {@code zyndex.list}, {@code zyndex.get} and
 * {@code zyndex.instances}. Every index is registered under its id and its slug; the main index ({@code main},
 * id {@code 0}) exists from the start.
 */
public final class ZyndexCommands {

    /** The logger of the Zyndex integration. */
    private static final Logger LOGGER = Logger.get("Zyndex");

    /** The registered indexes by id and by slug. */
    private static final HashMap<String, Zyndex> indexes = new HashMap<>();

    /** Not instantiable. */
    private ZyndexCommands() {
    }

    /**
     * Registers the main index and the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        MemoryZyndex main = new MemoryZyndex();
        main.slug("main");
        main.id("0");
        main.title("NEX App " + main.slug() + " Zyndex (" + main.id() + ")");
        main.version(Main.getNEXApp().getVersionBuild());
        main.owner("NEX App " + Main.getNEXApp().getVersion());
        addIndex(main);
        router.register("zyndex.list", _ -> list());
        router.register("zyndex.get", ZyndexCommands::get);
        router.register("zyndex.instances", ZyndexCommands::instances);
    }

    /**
     * @return the JSON of every registered index in the field {@code indexes}
     */
    private static ObjectNode list() {
        Collection<Zyndex> registered;
        synchronized (indexes) {
            registered = new LinkedHashSet<>(indexes.values());
        }
        ObjectNode response = Json.object();
        ArrayNode entries = response.putArray("indexes");
        for (Zyndex index : registered) {
            entries.add(index.json());
        }
        return response;
    }

    /**
     * @param request the payload contains {@code id}, the id or slug of the index
     * @return the JSON of the index
     * @throws IpcException with status {@code 404} if the index is unknown
     */
    private static ObjectNode get(IpcRequest request) {
        return requireIndex(request).json();
    }

    /**
     * @param request the payload contains {@code id}, the id or slug of the index
     * @return the {@code instances} array of the index, empty if it has none
     * @throws IpcException with status {@code 404} if the index is unknown
     */
    private static JsonNode instances(IpcRequest request) {
        JsonNode instances = requireIndex(request).json().get("instances");
        if (instances == null || !instances.isArray()) {
            return Json.array();
        }
        return instances;
    }

    /**
     * @param request the payload contains {@code id}, the id or slug of the index
     * @return the index
     * @throws IpcException with status {@code 404} if the index is unknown
     */
    private static Zyndex requireIndex(IpcRequest request) {
        String identifier = request.string("id");
        Zyndex index = identifier == null || identifier.isBlank() ? null : getIndex(identifier);
        if (index == null) {
            throw IpcException.notFound("Zyndex not found");
        }
        return index;
    }

    /**
     * Downloads a JSON object, for example a remote index.
     *
     * @param url the URL
     * @return the object, {@code null} if it couldn't be loaded
     */
    public static ObjectNode fetchJsonObject(String url) {
        return Http.getJson(url);
    }

    /**
     * @return the live map of the registered indexes by id and slug; synchronize on it while reading
     */
    public static HashMap<String, Zyndex> getIndexes() {
        return indexes;
    }

    /**
     * Replaces all registered indexes.
     *
     * @param indexes the new indexes by id or slug, duplicates are registered once
     * @return {@code true} if every index could be registered
     */
    public static boolean setIndexes(HashMap<String, Zyndex> indexes) {
        synchronized (ZyndexCommands.indexes) {
            return setIndexes(new LinkedHashSet<>(indexes.values()));
        }
    }

    /**
     * Replaces all registered indexes.
     *
     * @param indexes the new indexes
     * @return {@code true} if every index could be registered
     */
    public static boolean setIndexes(Zyndex... indexes) {
        return indexes != null && setIndexes(Arrays.asList(indexes));
    }

    /**
     * Replaces all registered indexes. Indexes whose id or slug is taken are skipped.
     *
     * @param indexes the new indexes
     * @return {@code true} if every index could be registered
     */
    public static boolean setIndexes(Collection<Zyndex> indexes) {
        synchronized (ZyndexCommands.indexes) {
            HashMap<String, Zyndex> replacement = new HashMap<>();
            boolean success = true;
            for (Zyndex index : indexes) {
                if (!register(replacement, index)) {
                    success = false;
                }
            }
            ZyndexCommands.indexes.clear();
            ZyndexCommands.indexes.putAll(replacement);
            return success;
        }
    }

    /**
     * @param identifier the id or slug
     * @return the index, {@code null} if it isn't registered
     */
    public static Zyndex getIndex(String identifier) {
        synchronized (indexes) {
            return indexes.get(identifier);
        }
    }

    /**
     * Registers an index under its id and slug.
     *
     * @param index the index
     * @return {@code false} if the index is {@code null} or its id or slug is taken
     */
    public static boolean addIndex(Zyndex index) {
        synchronized (indexes) {
            return register(indexes, index);
        }
    }

    /**
     * Registers an index in a map under its id and slug.
     *
     * @param registry the map
     * @param index    the index
     * @return {@code false} if the index is {@code null} or its id or slug is taken
     */
    private static boolean register(HashMap<String, Zyndex> registry, Zyndex index) {
        if (index == null) {
            return false;
        }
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
     * Removes an index.
     *
     * @param identifier the id or slug
     * @return {@code true} if it was registered
     */
    public static boolean removeIndex(String identifier) {
        synchronized (indexes) {
            return removeIndex(indexes.get(identifier));
        }
    }

    /**
     * Removes an index with its id and slug.
     *
     * @param index the index
     * @return {@code true} if it was registered
     */
    public static boolean removeIndex(Zyndex index) {
        if (index == null) {
            return false;
        }
        synchronized (indexes) {
            return indexes.values().removeIf(index::equals);
        }
    }
}
