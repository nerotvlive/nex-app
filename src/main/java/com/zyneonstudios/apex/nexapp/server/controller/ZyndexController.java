package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.Zyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.LocalZyndex;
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

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;

/** Serves the registered Zyndexes (indexes of instances and resources). Work in progress. */
@RestController
@RequestMapping({"/api/zyndex", "/api/index", "/api/zyndexes", "/api/indexes"})
public class ZyndexController {

    private static final Logger LOGGER = Logger.get("Zyndex");

    private static final HashMap<String, Zyndex> indexes = new HashMap<>();

    /** Registers the main Zyndex of NEX App. */
    public ZyndexController() {
        LocalZyndex main = new LocalZyndex();
        main.setSlug("main");
        main.setId("0");
        main.setTitle("NEX App "+main.getSlug()+" Zyndex ("+main.getId()+")");
        main.setVersion(Main.getNEXApp().getVersionBuild());
        main.setOwner("NEX App "+Main.getNEXApp().getVersion());
        addIndex(main);
    }

    /**
     * @return all registered Zyndexes
     */
    @GetMapping({"","/"})
    public ObjectNode getZyndex() {
        ObjectNode zyndexes = Json.mapper().createObjectNode();
        ArrayNode zyndexArray = Json.mapper().createArrayNode();
        for(Zyndex zyndex : new LinkedHashSet<>(indexes.values())) {
            zyndexArray.add(zyndex.getJson());
        }
        zyndexes.set("indexes", zyndexArray);

        return zyndexes;
    }

    /**
     * @param request the request, the path after the API prefix is the Zyndex id or slug
     * @return the Zyndex or a 404 error
     */
    @GetMapping("**")
    public JsonNode getZyndexById(HttpServletRequest request) {
        String[] path_ = getPath(request.getServletPath()).split("/");
        String id = path_[1];

        StringBuilder path = null;
        if(path_.length>2) {
            path = new StringBuilder();
            for(int i = 2; i < path_.length; i++) {
                path.append("/").append(path_[i]);
            }
        }

        if(path == null) {
            if (!id.isBlank() && !id.equals("/") && indexes.containsKey(id.replaceFirst("/", ""))) {
                Zyndex zyndex = indexes.get(id.replaceFirst("/", ""));
                return zyndex.getJson();
            } else {
                ObjectNode error = ApiController.error("404", "Zyndex with identifier " + id + " not found...", request);
                error.put("relativePath", id);
                return error;
            }
        } else {
            return Json.mapper().createArrayNode();
        }
    }

    private String getPath(String servletPathOrRequestURI) {
        return servletPathOrRequestURI.replace("/api/zyndexes","").replace("/api/zyndex","").replace("/api/indexes","").replace("/api/index","");
    }

    /**
     * @param url the URL of a JSON object
     * @return the object or {@code null} if it couldn't be loaded
     */
    public static ObjectNode fetchJsonObject(String url) {
        return Http.getJson(url);
    }

    /**
     * @return the registered Zyndexes by id and by slug
     */
    public static HashMap<String, Zyndex> getIndexes() {
        return indexes;
    }

    /**
     * Replaces all Zyndexes.
     *
     * @param indexes the new Zyndexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(HashMap<String, Zyndex> indexes) {
        return setIndexes(indexes.values());
    }

    /**
     * Replaces all Zyndexes.
     *
     * @param indexes the new Zyndexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(Zyndex... indexes) {
        ZyndexController.indexes.clear();
        boolean failed = false;
        try {
            for (Zyndex index : indexes) {
                if (!addIndex(index)) {
                    failed = true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to set indexes: "+e.getMessage());
            failed = true;
        }
        return !failed;
    }

    /**
     * Replaces all Zyndexes.
     *
     * @param indexes the new Zyndexes
     * @return {@code true} if all were added
     */
    public static boolean setIndexes(Collection<Zyndex> indexes) {
        return setIndexes(indexes.toArray(new Zyndex[0]));
    }

    /**
     * @param identifier the id or slug
     * @return the Zyndex or {@code null}
     */
    public static Zyndex getIndex(String identifier) {
        return indexes.get(identifier);
    }

    /**
     * @param index the Zyndex
     * @return {@code false} if its id or slug is already taken
     */
    public static boolean addIndex(Zyndex index) {
        String slug = index.getSlug();
        String id = index.getId();
        if(indexes.containsKey(slug)||indexes.containsKey(id)) {
            LOGGER.warn("Index with identifiers \"%s\"&&\"%s\" already exists!".formatted(slug, id));
            return false;
        }
        indexes.put(slug, index);
        indexes.put(id, index);
        return true;
    }

    /**
     * @param identifier the id or slug
     * @return {@code true} if a Zyndex was removed
     */
    public static boolean removeIndex(String identifier) {
        if(indexes.containsKey(identifier)) {
            return removeIndex(getIndex(identifier));
        }
        return false;
    }

    /**
     * @param index the Zyndex
     * @return {@code true} if it was removed
     */
    public static boolean removeIndex(Zyndex index) {
        if(indexes.containsValue(index)) {
            indexes.remove(index.getId(), index);
            indexes.remove(index.getSlug(), index);
            return true;
        }
        return false;
    }

}