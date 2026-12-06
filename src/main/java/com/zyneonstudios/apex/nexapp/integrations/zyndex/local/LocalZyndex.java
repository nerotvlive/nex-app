package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.PersistentZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.nio.file.Path;
import java.util.*;

/** An editable index whose changes are immediately persisted through JsonStorage. */
public class LocalZyndex extends MemoryZyndex implements PersistentZyndex {

    /** The storage containing the index metadata and resource definitions. */
    private final JsonStorage storage;

    /** Lookup table for the last observed storage generation. */
    private volatile ResourceIndex resourceIndex;

    /**
     * A detached snapshot of resources in file order with both lookup keys.
     *
     * @param revision the storage generation
     * @param ordered the resources in file order
     * @param byIdentifier the first matching resource for each ID or slug
     */
    private record ResourceIndex(long revision, List<ZyndexResource> ordered, Map<String, ZyndexResource> byIdentifier) {
    }

    /**
     * Opens the index and supplies defaults for missing fields.
     * @param path the path to the index JSON file
     */
    public LocalZyndex(String path) {
        this(new JsonStorage(path));
    }

    /**
     * Opens the index and supplies defaults for missing fields.
     * @param path the path to the index JSON file
     */
    public LocalZyndex(Path path) {
        this(path.toFile());
    }

    /**
     * Opens the index and supplies defaults for missing fields.
     * @param jsonFile the index JSON file
     */
    public LocalZyndex(File jsonFile) {
        this(new JsonStorage(jsonFile));
    }

    /**
     * Opens the index and supplies defaults for missing fields.
     * @param storage the storage containing the index
     */
    public LocalZyndex(JsonStorage storage) {
        this.storage = Objects.requireNonNull(storage);
        if (!load()) {
            throw new IllegalStateException("Could not load Zyndex " + storage.getJsonFile());
        }
    }

    /** {@return the index JSON file} */
    public File getFile() {
        return storage.getJsonFile();
    }

    /** {@return the index storage} */
    public JsonStorage getStorage() {
        return storage;
    }

    /** {@inheritDoc} */
    @Override
    public String title() {
        return storage.getString("title");
    }

    /** {@inheritDoc} */
    @Override
    public boolean title(String title) {
        return setText("title", title, null);
    }

    /** {@inheritDoc} */
    @Override
    public String id() {
        return storage.getString("id");
    }

    /** {@inheritDoc} */
    @Override
    public boolean id(String id, boolean overrideSlug) {
        return setText("id", id, overrideSlug ? "slug" : null);
    }

    /** {@inheritDoc} */
    @Override
    public String slug() {
        return storage.getString("slug");
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(String slug, boolean overrideId) {
        return setText("slug", slug, overrideId ? "id" : null);
    }

    /** {@inheritDoc} */
    @Override
    public String version() {
        return storage.getString("version");
    }

    /** {@inheritDoc} */
    @Override
    public boolean version(String version) {
        return setText("version", version, null);
    }

    /** {@inheritDoc} */
    @Override
    public String owner() {
        return storage.getString("owner");
    }

    /** {@inheritDoc} */
    @Override
    public boolean owner(String owner) {
        return setText("owner", owner, null);
    }

    /** Updates a text field and optionally its paired identifier in one write. */
    private boolean setText(String key, String value, String otherKey) {
        ObjectNode fields = Json.object().put(key, value);
        if (otherKey != null) fields.put(otherKey, value);
        return storage.updateFields(fields);
    }

    /** {@inheritDoc} */
    @Override
    public String[] contributors() {
        return readContributors(storage.getNode("contributors"));
    }

    /** {@inheritDoc} */
    @Override
    public Collection<String> contributorList() {
        return new ArrayList<>(Arrays.asList(contributors()));
    }

    /** Reads a detached list of contributors. */
    private static String[] readContributors(JsonNode node) {
        return node == null || node.isNull() ? new String[0] : Json.mapper().treeToValue(node, String[].class);
    }

    /** {@inheritDoc} */
    @Override
    public boolean contributors(Collection<String> contributors) {
        return contributors != null && storage.set("contributors", new ArrayList<>(contributors));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributor(String contributor) {
        return addContributors(Collections.singletonList(contributor));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributors(Collection<String> contributors) {
        if (contributors == null) return false;
        return storage.editRoot(root -> {
            List<String> result = new ArrayList<>(Arrays.asList(readContributors(root.get("contributors"))));
            boolean success = appendContributors(result, contributors);
            root.set("contributors", Json.mapper().valueToTree(result));
            return success;
        });
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributor(String contributor) {
        return removeContributors(Collections.singletonList(contributor));
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributors(Collection<String> contributors) {
        if (contributors == null) return false;
        return storage.editRoot(root -> {
            List<String> result = new ArrayList<>(Arrays.asList(readContributors(root.get("contributors"))));
            boolean success = deleteContributors(result, contributors);
            root.set("contributors", Json.mapper().valueToTree(result));
            return success;
        });
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource resource(String identifier) {
        return identifier == null ? null : currentResources().byIdentifier().get(identifier);
    }

    /** {@inheritDoc} */
    @Override
    public Collection<ZyndexResource> resourceList() {
        return new ArrayList<>(currentResources().ordered());
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource[] resources() {
        return currentResources().ordered().toArray(ZyndexResource[]::new);
    }

    /** Returns the cached lookup table for the current storage generation. */
    private ResourceIndex currentResources() {
        long revision = storage.revision();
        ResourceIndex snapshot = resourceIndex;
        if (snapshot != null && snapshot.revision() == revision) return snapshot;
        JsonNode node = storage.getNode("resources");
        if (node != null && !node.isNull() && !node.isArray()) {
            throw new IllegalArgumentException("Zyndex resources must be an array");
        }
        List<ZyndexResource> ordered = new ArrayList<>(node == null ? 0 : node.size());
        Map<String, ZyndexResource> byIdentifier = new HashMap<>();
        if (node != null) {
            for (JsonNode entry : node) {
                ZyndexResource resource = ZyndexResourceJson.read(entry);
                ordered.add(resource);
                byIdentifier.putIfAbsent(resource.id(), resource);
                byIdentifier.putIfAbsent(resource.slug(), resource);
            }
        }
        snapshot = new ResourceIndex(revision, ordered, byIdentifier);
        resourceIndex = snapshot;
        return snapshot;
    }

    /** Returns the resource array, creating it when absent. */
    private static ArrayNode resourceArray(ObjectNode root) {
        JsonNode resources = root.get("resources");
        if (resources == null || resources.isNull()) {
            ArrayNode array = Json.array();
            root.set("resources", array);
            return array;
        }
        if (resources instanceof ArrayNode array) return array;
        throw new IllegalArgumentException("Zyndex resources must be an array");
    }

    /** {@inheritDoc} */
    @Override
    public boolean resources(Collection<ZyndexResource> resources) {
        if (resources == null) return false;
        return storage.editRoot(root -> {
            ArrayNode array = Json.array();
            boolean success = appendResources(array, resources);
            root.set("resources", array);
            return success;
        });
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResource(ZyndexResource resource) {
        return addResources(Collections.singletonList(resource));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResources(Collection<ZyndexResource> resources) {
        return resources != null && storage.editRoot(root -> appendResources(resourceArray(root), resources));
    }

    /** Adds all valid, distinct resources, preserving successful additions when another entry is rejected. */
    private static boolean appendResources(ArrayNode array, Collection<ZyndexResource> resources) {
        Set<String> identifiers = new HashSet<>();
        for (JsonNode existing : array) {
            identifiers.add(existing.path("id").asString());
            identifiers.add(existing.path("slug").asString());
        }
        boolean success = true;
        for (ZyndexResource resource : resources) {
            String id = resource == null ? null : resource.id();
            String slug = resource == null ? null : resource.slug();
            if (id == null || slug == null || identifiers.contains(id) || identifiers.contains(slug)) {
                success = false;
                continue;
            }
            array.add(ZyndexResourceJson.write(resource));
            identifiers.add(id);
            identifiers.add(slug);
        }
        return success;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResource(String identifier) {
        if (identifier == null) return false;
        return storage.editRoot(root -> {
            ArrayNode array = resourceArray(root);
            for (int i = 0; i < array.size(); i++) {
                JsonNode entry = array.get(i);
                if (identifier.equals(entry.path("id").asString()) || identifier.equals(entry.path("slug").asString())) {
                    array.remove(i);
                    return true;
                }
            }
            return false;
        });
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResource(ZyndexResource resource) {
        return removeResources(Collections.singletonList(resource));
    }

    /** Identifies a stored resource for removal by object. */
    private record ResourceKey(String id, String slug) {
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResources(Collection<ZyndexResource> resources) {
        if (resources == null) return false;
        return storage.editRoot(root -> {
            Map<ResourceKey, Integer> requested = new HashMap<>();
            for (ZyndexResource resource : resources) {
                if (resource == null) continue;
                String id = resource.id();
                String slug = resource.slug();
                if (id != null && slug != null) requested.merge(new ResourceKey(id, slug), 1, Integer::sum);
            }
            ArrayNode array = resourceArray(root);
            int before = array.size();
            array.removeIf(entry -> {
                ResourceKey key = new ResourceKey(entry.path("id").asString(), entry.path("slug").asString());
                Integer count = requested.remove(key);
                if (count == null) return false;
                if (count > 1) requested.put(key, count - 1);
                return true;
            });
            return before - array.size() == resources.size();
        });
    }

    /** {@inheritDoc} */
    @Override
    public ObjectNode json() {
        return storage.getRoot().asObject();
    }

    /** Loads the index and persists defaults for fields missing from a new or existing file. */
    @Override
    public boolean load() {
        if (!storage.reload()) return false;
        return storage.editRoot(root -> {
            if (!root.has("title")) root.put("title", super.title());
            if (!root.has("id")) root.put("id", super.id());
            if (!root.has("slug")) root.put("slug", super.slug());
            if (!root.has("version")) root.put("version", super.version());
            if (!root.has("owner")) root.put("owner", super.owner());
            if (!root.has("contributors")) root.set("contributors", Json.array());
            resourceArray(root);
            return true;
        });
    }

    /** {@inheritDoc} */
    @Override
    public boolean reload() {
        return load();
    }

    /**
     * Changes are persisted immediately by the storage.
     *
     * @return whether the index file exists
     */
    @Override
    @Deprecated
    public boolean save() {
        return getFile().isFile();
    }

    /** {@return the JSON representation of the index} */
    @Override
    public String toString() {
        return json().toString();
    }
}
