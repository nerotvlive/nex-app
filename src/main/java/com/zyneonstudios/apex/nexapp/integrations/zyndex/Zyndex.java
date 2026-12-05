package com.zyneonstudios.apex.nexapp.integrations.zyndex;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import tools.jackson.databind.node.ObjectNode;

import java.util.Collection;

/** A read-only view of an index and its resources. */
public interface Zyndex {

    /** @return the display title */
    String getTitle();
    /** @return the identifier */
    String getId();
    /** @return the slug */
    String getSlug();
    /** @return the version */
    String getVersion();

    /** @return the owner */
    String getOwner();
    /** @return the contributors as an array */
    String[] getContributors();
    /** @return the contributor collection */
    Collection<String> getContributorList();

    /** @return the distinct resources as an array */
    ZyndexResource[] getResources();
    /** @return the distinct resource collection */
    Collection<ZyndexResource> getResourceList();
    /**
     * @param identifier the resource ID or slug
     * @return the matching resource or null if absent
     */
    ZyndexResource getResource(String identifier);

    /** @return the JSON representation of the index */
    ObjectNode getJson();
}