package com.zyneonstudios.apex.nexapp.integrations.zyndex;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;

import java.util.Collection;
import java.util.HashMap;
import java.util.UUID;

/** An index whose metadata, contributors and resources can be modified. */
public interface EditableZyndex extends Zyndex {

    /**
     * Replaces the title.
     * @param title the title to use
     * @return whether the operation succeeded
     */
    boolean setTitle(String title);

    /**
     * Replaces the id.
     * @param id the id to use
     * @return whether the operation succeeded
     */
    boolean setId(String id);

    /**
     * Replaces the id.
     * @param id the id to use
     * @return whether the operation succeeded
     */
    boolean setId(UUID id);

    /**
     * Replaces the id.
     * @param id the id to use
     * @param overrideSlug whether to also update the slug
     * @return whether the operation succeeded
     */
    boolean setId(String id, boolean overrideSlug);

    /**
     * Replaces the id.
     * @param id the id to use
     * @param overrideSlug whether to also update the slug
     * @return whether the operation succeeded
     */
    boolean setId(UUID id, boolean overrideSlug);

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @return whether the operation succeeded
     */
    boolean setSlug(String slug);

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @return whether the operation succeeded
     */
    boolean setSlug(UUID slug);

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @param overrideId whether to also update the ID
     * @return whether the operation succeeded
     */
    boolean setSlug(String slug, boolean overrideId);

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @param overrideId whether to also update the ID
     * @return whether the operation succeeded
     */
    boolean setSlug(UUID slug, boolean overrideId);

    /**
     * Replaces the version.
     * @param version the version to use
     * @return whether the operation succeeded
     */
    boolean setVersion(String version);

    /**
     * Replaces the owner.
     * @param owner the owner to use
     * @return whether the operation succeeded
     */
    boolean setOwner(String owner);

    /**
     * Replaces the owner.
     * @param owner the owner to use
     * @return whether the operation succeeded
     */
    boolean setOwner(UUID owner);

    /**
     * Replaces the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean setContributors(String... contributors);

    /**
     * Replaces the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean setContributors(Collection<String> contributors);

    /**
     * Adds the contributor.
     * @param contributor the contributor to use
     * @return whether the operation succeeded
     */
    boolean addContributor(String contributor);

    /**
     * Adds the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean addContributors(String... contributors);

    /**
     * Adds the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean addContributors(Collection<String> contributors);

    /**
     * Removes the contributor.
     * @param contributor the contributor to use
     * @return whether the operation succeeded
     */
    boolean removeContributor(String contributor);

    /**
     * Removes the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean removeContributors(String... contributors);

    /**
     * Removes the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean removeContributors(Collection<String> contributors);

    /**
     * Replaces the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean setResources(HashMap<String, ZyndexResource> resources);

    /**
     * Replaces the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean setResources(ZyndexResource... resources);

    /**
     * Replaces the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean setResources(Collection<ZyndexResource> resources);

    /**
     * Adds the resource.
     * @param resource the resource to use
     * @return whether the operation succeeded
     */
    boolean addResource(ZyndexResource resource);

    /**
     * Adds the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean addResources(ZyndexResource... resources);

    /**
     * Adds the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean addResources(Collection<ZyndexResource> resources);

    /**
     * Removes the resource.
     * @param resource the resource to use
     * @return whether the operation succeeded
     */
    boolean removeResource(ZyndexResource resource);

    /**
     * Removes the resource.
     * @param identifier the resource ID or slug
     * @return whether the operation succeeded
     */
    boolean removeResource(String identifier);

    /**
     * Removes the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean removeResources(ZyndexResource... resources);

    /**
     * Removes the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean removeResources(Collection<ZyndexResource> resources);
}