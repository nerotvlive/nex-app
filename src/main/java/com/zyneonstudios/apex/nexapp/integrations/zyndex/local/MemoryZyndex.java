package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.EditableZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/** An editable index held in memory, with resources indexed by ID and slug. */
public class MemoryZyndex implements EditableZyndex {

    /** Logger for rejected index edits. */
    private static final Logger LOGGER = Logger.get("Zyndex");

    /** Display title. */
    private String title = "New Zyndex";
    /** Published index version. */
    private String version = "0.0.1";

    /** Index identifier. */
    private String id = UUID.randomUUID().toString();
    /** Human-readable lookup key. */
    private String slug = "unknown-zyndex";

    /** Index owner. */
    private String owner = "Unknown";
    /** Contributors in declaration order. */
    private List<String> contributors = new ArrayList<>();
    /** One entry per resource, in insertion order. */
    private final Map<String, ZyndexResource> byId = new LinkedHashMap<>();
    /** Alternate lookup keys for the same resources. */
    private final Map<String, ZyndexResource> bySlug = new HashMap<>();

    /** Creates an empty index with a generated ID and default metadata. */
    public MemoryZyndex() {
    }

    /** {@inheritDoc} */
    @Override
    public String title() {
        return title;
    }

    /** {@inheritDoc} */
    @Override
    public boolean title(String title) {
        if (Objects.equals(title, this.title)) {
            return false;
        }
        this.title = title;
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public String id() {
        return id;
    }

    /** {@inheritDoc} */
    @Override
    public boolean id(String id, boolean overrideSlug) {
        boolean changed = !Objects.equals(this.id, id);
        this.id = id;
        if (overrideSlug) {
            changed |= !Objects.equals(this.slug, id);
            this.slug = id;
        }
        return changed;
    }

    /** {@inheritDoc} */
    @Override
    public String slug() {
        return slug;
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(String slug, boolean overrideId) {
        boolean changed = !Objects.equals(this.slug, slug);
        this.slug = slug;
        if (overrideId) {
            changed |= !Objects.equals(this.id, slug);
            this.id = slug;
        }
        return changed;
    }

    /** {@inheritDoc} */
    @Override
    public String version() {
        return version;
    }

    /** {@inheritDoc} */
    @Override
    public boolean version(String version) {
        if (Objects.equals(version, this.version)) {
            return false;
        }
        this.version = version;
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public String owner() {
        return owner;
    }

    /** {@inheritDoc} */
    @Override
    public boolean owner(String owner) {
        if (Objects.equals(owner, this.owner)) {
            return false;
        }
        this.owner = owner;
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public String[] contributors() {
        return contributors.toArray(String[]::new);
    }

    /** {@inheritDoc} */
    @Override
    public Collection<String> contributorList() {
        return contributors;
    }

    /** {@inheritDoc} */
    @Override
    public boolean contributors(Collection<String> contributors) {
        try {
            this.contributors = new ArrayList<>(contributors);
            return true;
        } catch (Exception e) {
            LOGGER.warn("Failed to set contributors for index {}: {}", id, e.getMessage());
            return false;
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributor(String contributor) {
        if (!contributors.contains(contributor)) {
            contributors.add(contributor);
            return true;
        }
        LOGGER.warn("Contributor {} already exists in index {}", contributor, id);
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributors(Collection<String> contributors) {
        return contributors != null && appendContributors(this.contributors, contributors);
    }

    /**
     * Appends each new contributor once and reports whether all names were new.
     *
     * @param stored    the contributors, changed in place
     * @param additions the names to add
     * @return {@code true} if all names were new
     */
    static boolean appendContributors(List<String> stored, Collection<String> additions) {
        Set<String> existing = new HashSet<>(stored);
        boolean success = true;
        for (String name : additions) {
            if (existing.add(name)) stored.add(name);
            else success = false;
        }
        return success;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributor(String contributor) {
        if (contributors.remove(contributor)) {
            return true;
        }
        LOGGER.warn("Contributor {} does not exist in index {}", contributor, id);
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributors(Collection<String> contributors) {
        return contributors != null && deleteContributors(this.contributors, contributors);
    }

    /**
     * Removes one occurrence per requested name, including duplicates in an imported index.
     *
     * @param stored   the contributors, changed in place
     * @param removals the names to remove
     * @return {@code true} if every name was found
     */
    static boolean deleteContributors(List<String> stored, Collection<String> removals) {
        Map<String, Integer> remaining = new HashMap<>();
        for (String name : removals) remaining.merge(name, 1, Integer::sum);
        stored.removeIf(name -> {
            Integer count = remaining.remove(name);
            if (count == null) return false;
            if (count > 1) remaining.put(name, count - 1);
            return true;
        });
        return remaining.isEmpty();
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource resource(String identifier) {
        ZyndexResource resource = byId.get(identifier);
        return resource != null ? resource : bySlug.get(identifier);
    }

    /** {@inheritDoc} */
    @Override
    public Collection<ZyndexResource> resourceList() {
        return new LinkedHashSet<>(byId.values());
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource[] resources() {
        return resourceList().toArray(ZyndexResource[]::new);
    }

    /** {@inheritDoc} */
    @Override
    public boolean resources(Collection<ZyndexResource> resources) {
        byId.clear();
        bySlug.clear();
        boolean failed = false;
        try {
            for (ZyndexResource resource : resources) {
                if (!addResource(resource)) {
                    failed = true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to set resources for index {}: {}", id, e.getMessage());
            failed = true;
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResource(ZyndexResource resource) {
        if (resource == null) return false;
        String id = resource.id();
        String slug = resource.slug();
        if (resource(id) != null || resource(slug) != null) {
            LOGGER.warn("Resource ID or slug already registered in {}: {} ({})", this.id, id, slug);
            return false;
        }
        byId.put(id, resource);
        bySlug.put(slug, resource);
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResources(Collection<ZyndexResource> resources) {
        boolean failed = false;
        for (ZyndexResource resource : resources) {
            if (!addResource(resource)) {
                failed = true;
            }
        }
        if (failed) {
            LOGGER.warn("Failed to add some resources in index {}", id);
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResource(String identifier) {
        ZyndexResource resource = resource(identifier);
        return resource != null && removeResource(resource);
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResource(ZyndexResource resource) {
        if (resource == null) return false;
        ZyndexResource existing = byId.get(resource.id());
        if (existing == null || !existing.equals(resource)) return false;
        byId.remove(existing.id());
        bySlug.remove(existing.slug());
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResources(Collection<ZyndexResource> resources) {
        boolean failed = false;
        for (ZyndexResource resource : resources) {
            if (!removeResource(resource)) {
                failed = true;
            }
        }
        if (failed) {
            LOGGER.warn("Failed to remove some resources in index {}", id);
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public ObjectNode json() {
        ObjectNode json = Json.object();
        json.put("title", title);
        json.put("version", version);
        json.put("slug", slug);
        json.put("id", id);
        json.put("owner", owner);

        ArrayNode contributors = Json.mapper().valueToTree(this.contributors);
        json.set("contributors", contributors);

        ArrayNode resources = Json.array();
        for (ZyndexResource resource : resourceList()) {
            resources.add(ZyndexResourceJson.write(resource));
        }
        json.set("resources", resources);

        return json;
    }
}
