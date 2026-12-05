package com.zyneonstudios.apex.nexapp.minecraft;

/**
 * A Maven coordinate like {@code group:artifact:version[:classifier][@extension]}.
 *
 * @param group      the group id
 * @param artifact   the artifact id
 * @param version    the version
 * @param classifier the classifier or {@code null}
 * @param extension  the file extension, {@code jar} by default
 */
public record MavenArtifact(String group, String artifact, String version, String classifier, String extension) {

    /**
     * Parses a coordinate.
     *
     * @param coordinate the coordinate, optionally wrapped in brackets like in Forge installer profiles
     * @return the artifact
     * @throws IllegalArgumentException if the coordinate has less than three parts
     */
    public static MavenArtifact parse(String coordinate) {
        String value = coordinate.strip();
        if (value.startsWith("[") && value.endsWith("]")) value = value.substring(1, value.length() - 1);
        String extension = "jar";
        int at = value.indexOf('@');
        if (at >= 0) {
            extension = value.substring(at + 1);
            value = value.substring(0, at);
        }
        String[] parts = value.split(":");
        if (parts.length < 3) throw new IllegalArgumentException("Invalid Maven coordinate: " + coordinate);
        return new MavenArtifact(parts[0], parts[1], parts[2], parts.length > 3 ? parts[3] : null, extension);
    }

    /**
     * @param classifier the classifier
     * @return the same artifact with another classifier
     */
    public MavenArtifact withClassifier(String classifier) {
        return new MavenArtifact(group, artifact, version, classifier, extension);
    }

    /**
     * @return the path inside a Maven repository, with forward slashes
     */
    public String path() {
        String file = artifact + "-" + version + (classifier == null ? "" : "-" + classifier) + "." + extension;
        return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + file;
    }

    /**
     * @return group, artifact and classifier, which identify a library independent of its version
     */
    public String key() {
        return group + ":" + artifact + (classifier == null ? "" : ":" + classifier);
    }

    @Override
    public String toString() {
        return group + ":" + artifact + ":" + version + (classifier == null ? "" : ":" + classifier) + ("jar".equals(extension) ? "" : "@" + extension);
    }
}
