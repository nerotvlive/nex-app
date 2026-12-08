package com.zyneonstudios.apex.nexapp.integrations.zyndex;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import tools.jackson.databind.node.ObjectNode;

import java.util.Collection;

/** A read-only view of an index and its resources. */
public interface Zyndex {

    /** {@return the display title} */
    String title();
    /** {@return the identifier} */
    String id();
    /** {@return the slug} */
    String slug();
    /** {@return the version} */
    String version();

    /** {@return the owner} */
    String owner();
    /** {@return the contributors as an array} */
    String[] contributors();
    /** {@return the contributor collection} */
    Collection<String> contributorList();

    /** {@return the distinct resources as an array} */
    ZyndexResource[] resources();
    /** {@return the distinct resource collection} */
    Collection<ZyndexResource> resourceList();
    /**
     * Finds a resource by either lookup key.
     * @param identifier the resource ID or slug
     * @return the matching resource or null if absent
     */
    ZyndexResource resource(String identifier);

    /** {@return the JSON representation of the index} */
    ObjectNode json();
}