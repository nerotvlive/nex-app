package com.zyneonstudios.apex.nexapp.integrations.nex.manager;

import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/**
 * The calls of the GitHub REST API the Zyndex manager needs: repositories, files, the Git database (blobs, trees,
 * commits, branches) and releases with their files. The token is only sent in the header and never logged.
 */
public final class GitHubClient {

    /** The API that is used when nothing else is given. */
    public static final String API = "https://api.github.com";

    /** The host files of releases are uploaded to. */
    public static final String UPLOADS = "https://uploads.github.com";

    /** How long a request may take. */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    /** How long an upload may take. */
    private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(30);

    /** The largest answer that is read, in bytes. */
    private static final int MAX_ANSWER = 16 * 1024 * 1024;

    /**
     * A failed request.
     */
    public static final class GitHubException extends IOException {

        /** The HTTP status, {@code 0} without an answer. */
        private final int status;

        /**
         * @param status  the HTTP status, {@code 0} without an answer
         * @param message what went wrong
         */
        public GitHubException(int status, String message) {
            super(message);
            this.status = status;
        }

        /**
         * @return the HTTP status, {@code 0} without an answer
         */
        public int status() {
            return status;
        }
    }

    /**
     * An entry of a tree that is written.
     *
     * @param path the path in the repository, with {@code /}
     * @param sha  the blob, {@code null} to delete the file
     */
    public record TreeEntry(String path, String sha) {
    }

    /** The token. */
    private final String token;

    /** The API base without a slash at the end. */
    private final String api;

    /** The upload base without a slash at the end. */
    private final String uploads;

    /** The HTTP client. */
    private final HttpClient http;

    /**
     * @param token a personal access token
     */
    public GitHubClient(String token) {
        this(token, API, UPLOADS, Http.client());
    }

    /**
     * @param token   a personal access token
     * @param api     the API base
     * @param uploads the upload base
     * @param http    the HTTP client
     */
    GitHubClient(String token, String api, String uploads, HttpClient http) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("No token");
        this.token = token.strip();
        this.api = api.endsWith("/") ? api.substring(0, api.length() - 1) : api;
        this.uploads = uploads.endsWith("/") ? uploads.substring(0, uploads.length() - 1) : uploads;
        this.http = http;
    }

    /**
     * @param text a part of a path
     * @return the part encoded for an address
     */
    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * @param path a path in a repository, with {@code /}
     * @return the path with every part encoded
     */
    static String encodePath(String path) {
        return String.join("/", java.util.Arrays.stream(path.split("/")).map(GitHubClient::encode).toList());
    }

    /**
     * @param owner the owner
     * @param repo  the repository
     * @return the path of the repository below the API
     */
    private static String repoPath(String owner, String repo) {
        return "/repos/" + encode(owner) + "/" + encode(repo);
    }

    /**
     * @param url    the address
     * @param accept the wanted type
     * @return a request with the headers of GitHub
     */
    private HttpRequest.Builder request(String url, String accept) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .header("Accept", accept)
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NEX App Zyndex manager");
    }

    /**
     * Sends a request and reads the answer.
     *
     * @param request the request
     * @return the answer, {@code null} for {@code 404}
     * @throws GitHubException if GitHub answers with another error
     * @throws IOException if GitHub can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private byte[] send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() == 404) return null;
        if (response.statusCode() / 100 != 2) {
            String message = "";
            try {
                message = Json.mapper().readTree(response.body()).path("message").asString("");
            } catch (JacksonException e) {
                message = "";
            }
            throw new GitHubException(response.statusCode(), "GitHub answered " + response.statusCode() + (message.isBlank() ? "" : ": " + message));
        }
        if (response.body().length > MAX_ANSWER) throw new GitHubException(0, "The answer is too large");
        return response.body();
    }

    /**
     * @param bytes an answer
     * @return the JSON of the answer, {@code null} without one
     * @throws GitHubException if it is no JSON
     */
    private static JsonNode json(byte[] bytes) throws GitHubException {
        if (bytes == null) return null;
        if (bytes.length == 0) return Json.object();
        try {
            return Json.mapper().readTree(bytes);
        } catch (JacksonException e) {
            throw new GitHubException(0, "GitHub sent no JSON");
        }
    }

    /**
     * @param method the method
     * @param path   the path below the API
     * @param body   the JSON body, {@code null} without one
     * @return the answer, {@code null} for {@code 404}
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode call(String method, String path, JsonNode body) throws IOException, InterruptedException {
        HttpRequest.Builder builder = request(api + path, "application/vnd.github+json");
        if (body == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofByteArray(Json.mapper().writeValueAsBytes(body)));
        return json(send(builder.build()));
    }

    /**
     * @param node an answer
     * @param what what was asked for, for the message
     * @return the answer
     * @throws GitHubException if it is missing
     */
    private static JsonNode required(JsonNode node, String what) throws GitHubException {
        if (node == null) throw new GitHubException(404, what + " not found");
        return node;
    }

    /**
     * @return the login of the owner of the token
     * @throws IOException if the token is invalid or GitHub can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String login() throws IOException, InterruptedException {
        return required(call("GET", "/user", null), "User").path("login").asString("");
    }

    /**
     * @param owner the owner
     * @param repo  the repository
     * @return the repository with {@code default_branch} and {@code permissions}, {@code null} if it doesn't exist or
     * the token can't see it
     * @throws IOException if GitHub can't be reached or answers with an error
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode repository(String owner, String repo) throws IOException, InterruptedException {
        return call("GET", repoPath(owner, repo), null);
    }

    /**
     * @param owner  the owner
     * @param repo   the repository
     * @param branch the branch
     * @return the commit the branch points to, {@code null} if the branch doesn't exist
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String head(String owner, String repo, String branch) throws IOException, InterruptedException {
        JsonNode ref = call("GET", repoPath(owner, repo) + "/git/ref/heads/" + encodePath(branch), null);
        return ref == null ? null : ref.path("object").path("sha").asString(null);
    }

    /**
     * @param owner the owner
     * @param repo  the repository
     * @param ref   a commit or branch
     * @param path  the path of the file
     * @return its content, {@code null} if it doesn't exist
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public byte[] file(String owner, String repo, String ref, String path) throws IOException, InterruptedException {
        return send(request(api + repoPath(owner, repo) + "/contents/" + encodePath(path) + "?ref=" + encode(ref),
                "application/vnd.github.raw+json").GET().build());
    }

    /**
     * @param owner  the owner
     * @param repo   the repository
     * @param commit a commit
     * @return its tree
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String treeOf(String owner, String repo, String commit) throws IOException, InterruptedException {
        return required(call("GET", repoPath(owner, repo) + "/git/commits/" + encode(commit), null), "Commit").path("tree").path("sha").asString();
    }

    /**
     * @param owner   the owner
     * @param repo    the repository
     * @param content the content of a file
     * @return the new blob
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String blob(String owner, String repo, byte[] content) throws IOException, InterruptedException {
        ObjectNode body = Json.object().put("content", Base64.getEncoder().encodeToString(content)).put("encoding", "base64");
        return required(call("POST", repoPath(owner, repo) + "/git/blobs", body), "Repository").path("sha").asString();
    }

    /**
     * @param owner   the owner
     * @param repo    the repository
     * @param base    the tree the changes are made to
     * @param entries the written and deleted files
     * @return the new tree
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String tree(String owner, String repo, String base, List<TreeEntry> entries) throws IOException, InterruptedException {
        ObjectNode body = Json.object().put("base_tree", base);
        ArrayNode tree = body.putArray("tree");
        for (TreeEntry entry : entries) {
            ObjectNode node = tree.addObject().put("path", entry.path()).put("mode", "100644").put("type", "blob");
            if (entry.sha() == null) node.putNull("sha");
            else node.put("sha", entry.sha());
        }
        return required(call("POST", repoPath(owner, repo) + "/git/trees", body), "Repository").path("sha").asString();
    }

    /**
     * @param owner   the owner
     * @param repo    the repository
     * @param message the message
     * @param tree    the tree
     * @param parent  the commit before
     * @return the new commit
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String commit(String owner, String repo, String message, String tree, String parent) throws IOException, InterruptedException {
        ObjectNode body = Json.object().put("message", message).put("tree", tree);
        body.putArray("parents").add(parent);
        return required(call("POST", repoPath(owner, repo) + "/git/commits", body), "Repository").path("sha").asString();
    }

    /**
     * Moves a branch to a commit that follows its current one.
     *
     * @param owner  the owner
     * @param repo   the repository
     * @param branch the branch
     * @param commit the commit
     * @throws GitHubException with status {@code 422} if the branch moved on in the meantime
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public void moveBranch(String owner, String repo, String branch, String commit) throws IOException, InterruptedException {
        required(call("PATCH", repoPath(owner, repo) + "/git/refs/heads/" + encodePath(branch), Json.object().put("sha", commit).put("force", false)), "Branch");
    }

    /**
     * @param owner the owner
     * @param repo  the repository
     * @param tag   the tag of a release
     * @return the release, {@code null} if there is none
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode release(String owner, String repo, String tag) throws IOException, InterruptedException {
        return call("GET", repoPath(owner, repo) + "/releases/tags/" + encode(tag), null);
    }

    /**
     * @param owner  the owner
     * @param repo   the repository
     * @param tag    the tag, created on the branch if it doesn't exist
     * @param name   the title of the release
     * @param branch the branch
     * @param notes  the text of the release
     * @return the release
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode createRelease(String owner, String repo, String tag, String name, String branch, String notes) throws IOException, InterruptedException {
        ObjectNode body = Json.object().put("tag_name", tag).put("name", name).put("target_commitish", branch).put("body", notes);
        return required(call("POST", repoPath(owner, repo) + "/releases", body), "Repository");
    }

    /**
     * @param owner the owner
     * @param repo  the repository
     * @param asset the id of a release file
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public void deleteAsset(String owner, String repo, long asset) throws IOException, InterruptedException {
        call("DELETE", repoPath(owner, repo) + "/releases/assets/" + asset, null);
    }

    /**
     * @param owner   the owner
     * @param repo    the repository
     * @param release the id of a release
     * @param name    the file name
     * @param file    the file
     * @return the uploaded release file with {@code size} and {@code browser_download_url}
     * @throws IOException if the upload fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode upload(String owner, String repo, long release, String name, Path file) throws IOException, InterruptedException {
        HttpRequest request = request(uploads + repoPath(owner, repo) + "/releases/" + release + "/assets?name=" + encode(name), "application/vnd.github+json")
                .timeout(UPLOAD_TIMEOUT).header("Content-Type", "application/octet-stream").POST(HttpRequest.BodyPublishers.ofFile(file)).build();
        return required(json(send(request)), "Release");
    }
}
