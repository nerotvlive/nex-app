package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/**
 * A relationship between a resource version and another resource in the index.
 *
 * @param resourceId the identifier of the referenced resource
 * @param versionId the identifier of a specific version, or null for any version
 * @param type the relationship to the referenced resource
 */
public record ZyndexResourceDependency(String resourceId, String versionId, Type type) {

    /** Relationship types for resource dependencies. */
    public enum Type {

        /** The referenced resource is needed for this version to work. */
        REQUIRED,
        /** The referenced resource adds optional functionality. */
        OPTIONAL,
        /** The referenced resource cannot be used together with this version. */
        INCOMPATIBLE,
        /** The referenced resource is already included in this version's file. */
        EMBEDDED
    }
}
