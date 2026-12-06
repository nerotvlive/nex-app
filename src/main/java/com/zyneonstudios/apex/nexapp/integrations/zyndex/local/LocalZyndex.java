package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.EditableZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/** An editable index held in memory, with resources indexed by ID and slug. */
public class LocalZyndex implements EditableZyndex {

    private static final Logger LOGGER = Logger.get("Zyndex");

    private String title = "New Zyndex";
    private String version = "0.0.1";

    private String id = UUID.randomUUID().toString();
    private String slug = "unknown-zyndex";

    private String owner = "Unknown";
    private ArrayList<String> contributors = new ArrayList<>();
    private HashMap<String, ZyndexResource> resources = new HashMap<>();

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
    public boolean id(String id) {
        return id(id,false);
    }

    /** {@inheritDoc} */
    @Override
    public boolean id(UUID id) {
        return id(id,false);
    }

    /** {@inheritDoc} */
    @Override
    public boolean id(String id, boolean overrideSlug) {
        if (Objects.equals(id, this.id)) {
            return false;
        }
        this.id = id;
        if(overrideSlug) {
            slug(id);
        }
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean id(UUID id, boolean overrideSlug) {
        return id(id.toString(),overrideSlug);
    }

    /** {@inheritDoc} */
    @Override
    public String slug() {
        return slug;
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(String slug) {
        return slug(slug,false);
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(UUID slug) {
        return slug(slug.toString(),false);
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(String slug, boolean overrideId) {
        if (Objects.equals(slug, this.slug)) {
            return false;
        }
        this.slug = slug;
        if(overrideId) {
            id(slug);
        }
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean slug(UUID slug, boolean overrideId) {
        return slug(slug.toString(),overrideId);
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
    public boolean owner(UUID owner) {
        return owner(owner.toString());
    }

    /** {@inheritDoc} */
    @Override
    public String[] contributors() {
        return contributors.toArray(new String[0]);
    }

    /** {@inheritDoc} */
    @Override
    public Collection<String> contributorList() {
        return contributors;
    }

    /** {@inheritDoc} */
    @Override
    public boolean contributors(String... contributors) {
        return contributors(new ArrayList<>(Arrays.asList(contributors)));
    }

    /** {@inheritDoc} */
    @Override
    public boolean contributors(Collection<String> contributors) {
        try {
            this.contributors = new ArrayList<>(contributors);
            return true;
        } catch (Exception e) {
            LOGGER.warn("Failed to set contributors for Zyndex "+title+" ("+slug+"/"+id+"): " + e.getMessage());
            return false;
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributor(String contributor) {
        if(!contributors.contains(contributor)) {
            contributors.add(contributor);
            return true;
        } else {
            LOGGER.warn("Failed to add contributor "+contributor+" for Zyndex "+title+" ("+slug+"/"+id+"): Contributor already exists");
        }
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributors(String... contributors) {
        return addContributors(new ArrayList<>(Arrays.asList(contributors)));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addContributors(Collection<String> contributors) {
        boolean failed = false;
        try {
            for (String contributor : contributors) {
                if (!addContributor(contributor)) {
                    failed = true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to add contributors for Zyndex "+title+" ("+slug+"/"+id+"): " + e.getMessage());
            failed = true;
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributor(String contributor) {
        if(contributors.contains(contributor)) {
            contributors.remove(contributor);
            return true;
        } else {
            LOGGER.warn("Failed to remove contributor "+contributor+" for Zyndex "+title+" ("+slug+"/"+id+"): Contributor does not exist");
        }
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributors(String... contributors) {
        return removeContributors(Arrays.asList(contributors));
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeContributors(Collection<String> contributors) {
        boolean failed = false;
        try {
            for (String contributor : contributors) {
                if (!removeContributor(contributor)) {
                    failed = true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to remove contributors for Zyndex "+title+" ("+slug+"/"+id+"): "+e.getMessage());
            failed = true;
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource resource(String identifier) {
        return resources.get(identifier);
    }

    /** {@inheritDoc} */
    @Override
    public Collection<ZyndexResource> resourceList() {
        return new HashSet<>(resources.values());
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource[] resources() {
        return new HashSet<>(resources.values()).toArray(new ZyndexResource[0]);
    }

    /** {@inheritDoc} */
    @Override
    public boolean resources(ZyndexResource... resources) {
        return resources(Arrays.asList(resources));
    }

    /** {@inheritDoc} */
    @Override
    public boolean resources(Collection<ZyndexResource> resources) {
        this.resources = new HashMap<>();
        boolean failed = false;
        try {
            for(ZyndexResource resource : resources) {
                if(!addResource(resource)) {
                    failed = true;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to set resources for Zyndex "+title+" ("+slug+"/"+id+"): " + e.getMessage());
            failed = true;
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public boolean resources(HashMap<String, ZyndexResource> resources) {
        return resources(new HashSet<>(resources.values()));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResource(ZyndexResource resource) {
        if (resource == null) return false;
        String id = resource.id();
        String slug = resource.slug();
        if(resources.containsKey(id)) {
            LOGGER.warn("Could not add resource " + resource.title() + "(" + slug + "/" + id + "). The ID \"" + id + "\" does already exist in Zyndex " + title + " (" + this.slug + "/" + this.id + ")");
            return false;
        }
        if(resources.containsKey(slug)) {
            LOGGER.warn("Could not add resource " + resource.title() + "(" + slug + "/" + id + "). The Slug \"" + slug + "\" does already exist in Zyndex " + title + " (" + this.slug + "/" + this.id + ")");
            return false;
        }
        resources.put(id, resource);
        resources.put(slug, resource);
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResources(ZyndexResource... resources) {
        return addResources(Arrays.asList(resources));
    }

    /** {@inheritDoc} */
    @Override
    public boolean addResources(Collection<ZyndexResource> resources) {
        boolean failed = false;
        for(ZyndexResource resource : resources) {
            if(!addResource(resource)) {
                failed = true;
            }
        }
        if(failed) {
            LOGGER.warn("Failed to add resources for Zyndex "+title+" ("+slug+"/"+id+")");
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResource(String identifier) {
        if(resources.containsKey(identifier)) {
            return removeResource(resources.get(identifier));
        }
        LOGGER.warn("Could not remove resource resource with id "+identifier+". It does not exist in Zyndex "+title+" ("+this.slug+"/"+this.id+")");
        return false;
    }

    /** {@inheritDoc} */
    public boolean removeResource(ZyndexResource resource) {
        if (resource == null) return false;
        return removeResource(resource.id(), resource);
    }

    /** Removes both index keys when the identifier maps to the given resource. */
    private boolean removeResource(String identifier, ZyndexResource resource) {
        if(resources.containsKey(identifier) && resources.get(identifier).equals(resource)) {
            resources.remove(identifier);
            resources.remove(resource.id());
            resources.remove(resource.slug());
            return true;
        }
        LOGGER.warn("Could not remove resource with id "+resource.title()+"("+resource.slug()+"/"+identifier+"). It does not exist or matches the given resource in Zyndex "+title+" ("+this.slug+"/"+this.id+")");
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResources(ZyndexResource... resources) {
        return removeResources(Arrays.asList(resources));
    }

    /** {@inheritDoc} */
    @Override
    public boolean removeResources(Collection<ZyndexResource> resources) {
        boolean failed = false;
        for(ZyndexResource resource : resources) {
            if(!removeResource(resource)) {
                failed = true;
            }
        }
        if(failed) {
            LOGGER.warn("Failed to remove resources for Zyndex "+title+" ("+slug+"/"+id+")");
        }
        return !failed;
    }

    /** {@inheritDoc} */
    @Override
    public ObjectNode json() {
        ObjectMapper objectMapper = new ObjectMapper();
        ObjectNode json = objectMapper.createObjectNode();
        json.put("title", title);
        json.put("version",version);
        json.put("slug", slug);
        json.put("id", id);
        json.put("owner",owner);

        ArrayNode contributors = objectMapper.valueToTree(this.contributors);
        json.set("contributors", contributors);

        ArrayNode resources = objectMapper.valueToTree(resourceList());
        json.set("resources", resources);

        return json;
    }
}
