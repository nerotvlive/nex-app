package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

import java.net.URL;

/** Metadata for a specific published version of a resource. */
public interface ZyndexResourceVersion {

    /** {@return the identifier of this version within its resource} */
    String id();

    /** {@return the published version number or label} */
    String version();

    /** {@return the release channel} */
    ZyndexResourceVersionType versionType();

    /** {@return the resource type} */
    ZyndexResourceType type();

    /** {@return the download URL of this version} */
    URL downloadUrl();

    /** {@return the publisher of this version} */
    String publisher();

    /** {@return the supported Minecraft version IDs, or an empty array if unspecified} */
    String[] gameVersions();

    /** {@return the dependencies and incompatibilities of this version, or an empty array if none are declared} */
    ZyndexResourceDependency[] dependencies();
}
