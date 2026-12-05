package com.zyneonstudios.apex.nexapp.minecraft;

/**
 * A Minecraft version from Mojang's version manifest.
 *
 * @param id          the version id, for example {@code 1.21.1} or {@code 24w14a}
 * @param type        {@code release}, {@code snapshot}, {@code old_beta} or {@code old_alpha}
 * @param url         where the version file is downloaded from
 * @param sha1        the SHA-1 checksum of the version file
 * @param releaseTime when the version was released, as ISO-8601 text
 */
public record GameVersion(String id, String type, String url, String sha1, String releaseTime) {

    /**
     * @return {@code true} for full releases
     */
    public boolean isRelease() {
        return "release".equals(type);
    }
}
