package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URL;

import static com.zyneonstudios.apex.nexapp.integrations.zyndex.local.ZyndexResourceJson.value;

/**
 * A detached resource definition backed by its stored JSON.
 * @param data the resource object in the index snapshot
 */
record StoredResource(ObjectNode data) implements ZyndexResource {

    /** {@inheritDoc} */
    @Override
    public String title() {
        return value(data, "title", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String id() {
        return value(data, "id", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String slug() {
        return value(data, "slug", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String origin() {
        return value(data, "origin", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String owner() {
        return value(data, "owner", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public boolean hidden() {
        return data.path("hidden").asBoolean(false);
    }

    /** {@inheritDoc} */
    @Override
    public String[] contributors() {
        return value(data, "contributors", String[].class, new String[0]);
    }

    /** {@inheritDoc} */
    @Override
    public String summary() {
        return value(data, "summary", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String description() {
        return value(data, "description", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String[] additionalTags() {
        return value(data, "additionalTags", String[].class, new String[0]);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceEnvironment environment() {
        return value(data, "environment", ZyndexResourceEnvironment.class, ZyndexResourceEnvironment.UNKNOWN);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceType type() {
        return value(data, "type", ZyndexResourceType.class, ZyndexResourceType.CUSTOM);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceVersion latestVersion() {
        return StoredVersion.read(data.get("latestVersion"), type(), ZyndexResourceVersionType.RELEASE);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceVersion[] versions() {
        return versions("versions", ZyndexResourceVersionType.RELEASE);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceVersion[] betaVersions() {
        return versions("betaVersions", ZyndexResourceVersionType.BETA);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceVersion[] alphaVersions() {
        return versions("alphaVersions", ZyndexResourceVersionType.ALPHA);
    }

    /**
     * Reads all versions in the specified release channel.
     *
     * @param name    the property holding the versions
     * @param channel the release channel
     * @return the versions
     */
    private ZyndexResourceVersion[] versions(String name, ZyndexResourceVersionType channel) {
        JsonNode versions = data.path(name);
        ZyndexResourceVersion[] result = new ZyndexResourceVersion[versions.size()];
        ZyndexResourceType resourceType = type();
        int i = 0;
        for (JsonNode version : versions) result[i++] = StoredVersion.read(version, resourceType, channel);
        return result;
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceCategory[] categories() {
        return value(data, "categories", ZyndexResourceCategory.Definition[].class, new ZyndexResourceCategory.Definition[0]);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceStyle style() {
        return value(data, "style", StoredStyle.class, null);
    }

    /**
     * A stored resource style.
     * @param backgroundUrl the background image
     * @param iconUrl the icon image
     * @param logoUrl the logo image
     * @param thumbnailUrl the thumbnail image
     */
    private record StoredStyle(URL backgroundUrl, URL iconUrl, URL logoUrl, URL thumbnailUrl)
            implements ZyndexResourceStyle {
    }
}
