package com.zyneonstudios.apex.nexapp.integrations.zyndex;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.UUID;

/**
 * An index whose metadata, contributors and resources can be modified. A bulk addition or removal
 * returns false if any entry is rejected. Successful edits in the same batch are retained.
 */
public interface EditableZyndex extends Zyndex {

    /**
     * Replaces the title.
     * @param title the title to use
     * @return whether the metadata changed
     */
    boolean title(String title);

    /**
     * Replaces the ID.
     * @param id the ID to use
     * @return whether the metadata changed
     */
    default boolean id(String id) {
        return id(id, false);
    }

    /**
     * Replaces the ID.
     * @param id the ID to use
     * @return whether the metadata changed
     */
    default boolean id(UUID id) {
        return id(id.toString(), false);
    }

    /**
     * Replaces the ID.
     * @param id the ID to use
     * @param overrideSlug whether to also update the slug
     * @return whether the metadata changed
     */
    boolean id(String id, boolean overrideSlug);

    /**
     * Replaces the ID.
     * @param id the ID to use
     * @param overrideSlug whether to also update the slug
     * @return whether the metadata changed
     */
    default boolean id(UUID id, boolean overrideSlug) {
        return id(id.toString(), overrideSlug);
    }

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @return whether the metadata changed
     */
    default boolean slug(String slug) {
        return slug(slug, false);
    }

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @return whether the metadata changed
     */
    default boolean slug(UUID slug) {
        return slug(slug.toString(), false);
    }

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @param overrideId whether to also update the ID
     * @return whether the metadata changed
     */
    boolean slug(String slug, boolean overrideId);

    /**
     * Replaces the slug.
     * @param slug the slug to use
     * @param overrideId whether to also update the ID
     * @return whether the metadata changed
     */
    default boolean slug(UUID slug, boolean overrideId) {
        return slug(slug.toString(), overrideId);
    }

    /**
     * Replaces the version.
     * @param version the version to use
     * @return whether the metadata changed
     */
    boolean version(String version);

    /**
     * Replaces the owner.
     * @param owner the owner to use
     * @return whether the metadata changed
     */
    boolean owner(String owner);

    /**
     * Replaces the owner.
     * @param owner the owner to use
     * @return whether the metadata changed
     */
    default boolean owner(UUID owner) {
        return owner(owner.toString());
    }

    /**
     * Replaces the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    default boolean contributors(String... contributors) {
        return contributors(Arrays.asList(contributors));
    }

    /**
     * Replaces the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean contributors(Collection<String> contributors);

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
    default boolean addContributors(String... contributors) {
        return addContributors(Arrays.asList(contributors));
    }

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
    default boolean removeContributors(String... contributors) {
        return removeContributors(Arrays.asList(contributors));
    }

    /**
     * Removes the contributors.
     * @param contributors the contributors to use
     * @return whether the operation succeeded
     */
    boolean removeContributors(Collection<String> contributors);

    /**
     * Replaces the resources. Multiple keys may refer to the same resource.
     * @param resources the resources keyed by identifier
     * @return whether every distinct resource was accepted
     */
    default boolean resources(HashMap<String, ZyndexResource> resources) {
        return resources(new LinkedHashSet<>(resources.values()));
    }

    /**
     * Replaces the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    default boolean resources(ZyndexResource... resources) {
        return resources(Arrays.asList(resources));
    }

    /**
     * Replaces the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean resources(Collection<ZyndexResource> resources);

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
    default boolean addResources(ZyndexResource... resources) {
        return addResources(Arrays.asList(resources));
    }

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
    default boolean removeResources(ZyndexResource... resources) {
        return removeResources(Arrays.asList(resources));
    }

    /**
     * Removes the resources.
     * @param resources the resources to use
     * @return whether the operation succeeded
     */
    boolean removeResources(Collection<ZyndexResource> resources);
}
