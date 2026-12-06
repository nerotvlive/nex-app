package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** Metadata describing a resource in an index. */
public interface ZyndexResource {

    /** {@return the display title} */
    String title();
    /** {@return the identifier} */
    String id();
    /** {@return the slug} */
    String slug();
    /** {@return the latest version} */
    ZyndexResourceVersion latestVersion();
    /** {@return the origin of the resource} */
    String origin();
    /** {@return the owner} */
    String owner();
    /** {@return the contributors} */
    String[] contributors();
    /** {@return whether the resource is hidden} */
    boolean hidden();

    /** {@return the release versions} */
    ZyndexResourceVersion[] versions();
    /** {@return the beta versions} */
    ZyndexResourceVersion[] betaVersions();
    /** {@return the alpha versions} */
    ZyndexResourceVersion[] alphaVersions();

    /** {@return the short summary} */
    String summary();
    /** {@return the full description} */
    String description();

    /** {@return the resource categories} */
    ZyndexResourceCategory[] categories();
    /** {@return the additional tags of the resource} */
    String[] additionalTags();
    /** {@return the supported environment} */
    ZyndexResourceEnvironment environment();
    /** {@return the resource type} */
    ZyndexResourceType type();
    /** {@return the resource style} */
    ZyndexResourceStyle style();

}
