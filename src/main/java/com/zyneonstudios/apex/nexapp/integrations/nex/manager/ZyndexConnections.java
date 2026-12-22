package com.zyneonstudios.apex.nexapp.integrations.nex.manager;

import com.zyneonstudios.apex.nexapp.auth.CredentialStore;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The repositories the Zyndex manager knows. The list is kept in a JSON file, the tokens only in the secret store of
 * the operating system.
 */
public final class ZyndexConnections {

    /** A GitHub user, organization or repository name. */
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}");

    /** A branch name. */
    static final Pattern BRANCH = Pattern.compile("[A-Za-z0-9_./-]{1,200}");

    /** A folder in the repository, empty for the root. */
    static final Pattern FOLDER = Pattern.compile("([A-Za-z0-9_-][A-Za-z0-9_.-]*(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)*)?");

    /** The most repositories that can be added. */
    static final int MAX_CONNECTIONS = 32;

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ZyndexManager");

    /**
     * A repository with a Zyndex.
     *
     * @param id        eight hex digits, also the key of the token
     * @param owner     the owner
     * @param repo      the repository
     * @param branch    the branch
     * @param folder    the folder of {@code index.json}, empty for the root
     * @param publicUrl the address the folder is served at, ending with {@code /}
     */
    public record Connection(String id, String owner, String repo, String branch, String folder, String publicUrl) {

        /**
         * @param path a path relative to the folder
         * @return the path in the repository
         */
        public String path(String path) {
            return folder.isEmpty() ? path : folder + "/" + path;
        }

        /**
         * @return the address of {@code index.json}
         */
        public String indexUrl() {
            return publicUrl + "index.json";
        }
    }

    /** The file the list is kept in. */
    private final Path file;

    /** The tokens. */
    private final CredentialStore tokens;

    /** The repositories. */
    private final List<Connection> connections = new ArrayList<>();

    /**
     * @param file   the file the list is kept in
     * @param tokens the secret store of the tokens
     */
    public ZyndexConnections(Path file, CredentialStore tokens) {
        this.file = file;
        this.tokens = tokens;
        load();
    }

    /**
     * @param owner  the owner
     * @param repo   the repository
     * @param folder the folder
     * @return the GitHub Pages address of the folder, ending with {@code /}
     */
    static String pagesUrl(String owner, String repo, String folder) {
        String host = owner.toLowerCase(Locale.ROOT) + ".github.io";
        String base = repo.equalsIgnoreCase(host) ? "https://" + host + "/" : "https://" + host + "/" + repo + "/";
        return folder.isEmpty() ? base : base + folder + "/";
    }

    /**
     * @return the repositories
     */
    public synchronized List<Connection> list() {
        return List.copyOf(connections);
    }

    /**
     * @param id a repository
     * @return it, {@code null} if it is unknown
     */
    public synchronized Connection get(String id) {
        return connections.stream().filter(connection -> connection.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * @param id a repository
     * @return {@code true} if a token is saved for it
     */
    public boolean hasToken(String id) {
        return token(id) != null;
    }

    /**
     * @param id a repository
     * @return its token, {@code null} if none is saved; it never leaves the backend
     */
    public String token(String id) {
        if (get(id) == null) return null;
        return tokens.load(id);
    }

    /**
     * @param id    a repository
     * @param token the new token
     * @throws IllegalArgumentException if the repository is unknown
     */
    public void setToken(String id, String token) {
        if (get(id) == null) throw new IllegalArgumentException("Unknown repository");
        tokens.save(id, token);
    }

    /**
     * Adds a repository.
     *
     * @param owner     the owner
     * @param repo      the repository
     * @param branch    the branch
     * @param folder    the folder, empty for the root
     * @param publicUrl the address the folder is served at, {@code null} or blank for its GitHub Pages address
     * @param token     the token
     * @return the new repository
     * @throws IllegalArgumentException if a value is invalid, the folder is known or the list is full
     */
    public synchronized Connection add(String owner, String repo, String branch, String folder, String publicUrl, String token) {
        String cleanFolder = folder == null ? "" : folder.strip().replaceAll("^/+|/+$", "");
        if (owner == null || !NAME.matcher(owner).matches() || repo == null || !NAME.matcher(repo).matches()) throw new IllegalArgumentException("Invalid repository");
        if (branch == null || !BRANCH.matcher(branch).matches() || branch.contains("..")) throw new IllegalArgumentException("Invalid branch");
        if (!FOLDER.matcher(cleanFolder).matches() || cleanFolder.contains("..")) throw new IllegalArgumentException("Invalid folder");
        if (connections.size() >= MAX_CONNECTIONS) throw new IllegalArgumentException("Too many repositories");
        if (connections.stream().anyMatch(c -> c.owner().equalsIgnoreCase(owner) && c.repo().equalsIgnoreCase(repo) && c.branch().equals(branch) && c.folder().equals(cleanFolder))) {
            throw new IllegalArgumentException("The folder was added already");
        }
        String url = publicUrl == null || publicUrl.isBlank() ? pagesUrl(owner, repo, cleanFolder) : publicUrl.strip();
        if (!url.startsWith("https://") || url.length() > 300) throw new IllegalArgumentException("Invalid address");
        if (!url.endsWith("/")) url += "/";
        Connection connection = new Connection(newId(), owner, repo, branch, cleanFolder, url);
        connections.add(connection);
        save();
        tokens.save(connection.id(), token);
        return connection;
    }

    /**
     * Removes a repository and its token; nothing in the repository is changed.
     *
     * @param id the repository
     * @return {@code true} if it was removed
     */
    public synchronized boolean remove(String id) {
        boolean removed = connections.removeIf(connection -> connection.id().equals(id));
        if (removed) {
            save();
            tokens.delete(id);
        }
        return removed;
    }

    /**
     * @return eight random hex digits that no repository uses yet
     */
    private String newId() {
        SecureRandom random = new SecureRandom();
        while (true) {
            byte[] bytes = new byte[4];
            random.nextBytes(bytes);
            String id = HexFormat.of().formatHex(bytes);
            if (get(id) == null) return id;
        }
    }

    /**
     * Reads the list; a broken file is logged and ignored.
     */
    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            for (Connection connection : Json.mapper().readValue(file.toFile(), new TypeReference<List<Connection>>() {
            })) {
                if (connection != null && connection.id() != null && connection.id().matches("[0-9a-f]{8}") && connection.publicUrl() != null
                        && connection.publicUrl().startsWith("https://") && connection.folder() != null) {
                    connections.add(connection);
                }
            }
        } catch (JacksonException e) {
            LOGGER.warn("The Zyndex repositories couldn't be read: " + e.getMessage());
        }
    }

    /**
     * Writes the list; failures are logged.
     */
    private void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Json.mapper().writeValue(temporary.toFile(), connections);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            LOGGER.warn("The Zyndex repositories couldn't be saved: " + e.getMessage());
        }
    }
}
