package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/**
 * A Minecraft data or resource pack format consisting of a major and minor version.
 *
 * @param major the major format version
 * @param minor the minor format version
 */
public record ZyndexPackFormat(int major, int minor) {

    /**
     * Creates a pack format with non-negative version components.
     *
     * @throws IllegalArgumentException if either component is negative
     */
    public ZyndexPackFormat {
        if (major < 0 || minor < 0) {
            throw new IllegalArgumentException("Pack format components must be non-negative");
        }
    }
}
