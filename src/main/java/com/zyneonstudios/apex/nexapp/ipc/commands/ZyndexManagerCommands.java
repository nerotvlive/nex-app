package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.auth.CredentialStore;
import com.zyneonstudios.apex.nexapp.integrations.nex.manager.GitHubClient;
import com.zyneonstudios.apex.nexapp.integrations.nex.manager.ZyndexConnections;
import com.zyneonstudios.apex.nexapp.integrations.nex.manager.ZyndexDraft;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackExporter;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The commands of the Zyndex manager window ({@code zyndexManager.*}): the GitHub repositories with their tokens, the
 * draft of an index, its projects and versions, and the publish. Tokens go from the window to the secret store and
 * never back; the window only learns whether one is saved.
 */
final class ZyndexManagerCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ZyndexManager");

    /** The longest token that is accepted. */
    private static final int MAX_TOKEN = 512;

    /** The repositories, created on first use. */
    private static volatile ZyndexConnections connections;

    /** The open drafts by repository. */
    private static final Map<String, ZyndexDraft> drafts = new ConcurrentHashMap<>();

    /**
     * Only static methods.
     */
    private ZyndexManagerCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("zyndexManager.connections", _ -> list());
        router.register("zyndexManager.connect", ZyndexManagerCommands::connect);
        router.register("zyndexManager.setToken", ZyndexManagerCommands::setToken);
        router.register("zyndexManager.disconnect", ZyndexManagerCommands::disconnect);
        router.register("zyndexManager.open", ZyndexManagerCommands::open);
        router.register("zyndexManager.setIndex", request -> change(request, draft -> draft.setIndex(request.string("indexId"), request.string("title"), request.string("owner"))));
        router.register("zyndexManager.saveProject", request -> change(request, draft -> draft.saveProject(request.field("project"))));
        router.register("zyndexManager.removeVersion", request -> change(request, draft -> draft.removeVersion(request.string("project"), request.string("version"))));
        router.register("zyndexManager.removeProject", request -> change(request, draft -> draft.removeProject(request.string("project"))));
        router.register("zyndexManager.addVersion", ZyndexManagerCommands::addVersion);
        router.register("zyndexManager.discard", ZyndexManagerCommands::discard);
        router.register("zyndexManager.publish", ZyndexManagerCommands::publish);
    }

    /**
     * @return the repositories, kept in {@code <app>/data/zyndexRepositories.json}, the tokens in the secret store
     */
    private static ZyndexConnections connections() {
        ZyndexConnections current = connections;
        if (current == null) {
            synchronized (ZyndexManagerCommands.class) {
                current = connections;
                if (current == null) {
                    Path data = Main.getAppDirectory().resolve("data");
                    Path secrets = CredentialStore.prepareDirectory(data).resolve("zyndex");
                    current = new ZyndexConnections(data.resolve("zyndexRepositories.json"), new CredentialStore("NEX App Zyndex", secrets));
                    connections = current;
                }
            }
        }
        return current;
    }

    /**
     * @return the repositories with {@code hasToken} instead of the token
     */
    private static ArrayNode list() {
        ArrayNode list = Json.array();
        for (ZyndexConnections.Connection connection : connections().list()) {
            list.add(describe(connection));
        }
        return list;
    }

    /**
     * @param connection a repository
     * @return what the window shows of it
     */
    private static ObjectNode describe(ZyndexConnections.Connection connection) {
        return Json.mapper().<ObjectNode>valueToTree(connection).put("indexUrl", connection.indexUrl()).put("hasToken", connections().hasToken(connection.id()));
    }

    /**
     * @param request a request with a {@code token}
     * @return the token
     * @throws IpcException with status {@code 400} if it is missing or too long
     */
    private static String token(IpcRequest request) {
        String token = request.string("token");
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN || token.strip().contains(" ")) throw IpcException.badRequest("Invalid token");
        return token.strip();
    }

    /**
     * Checks that a token can push to a repository.
     *
     * @param token the token
     * @param owner the owner
     * @param repo  the repository
     * @return the repository as GitHub sends it
     * @throws IpcException with status {@code 401} for an invalid token, {@code 403} without push rights, {@code 404}
     *                      if the token can't see the repository and {@code 502} if GitHub can't be reached
     */
    private static JsonNode verify(String token, String owner, String repo) {
        try {
            JsonNode repository = new GitHubClient(token).repository(owner, repo);
            if (repository == null) throw IpcException.notFound("Repository not found");
            if (!repository.path("permissions").path("push").asBoolean(false)) throw new IpcException(403, "The token can't push to the repository");
            return repository;
        } catch (IOException e) {
            throw failure(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * Adds a repository after checking the token.
     *
     * @param request the payload contains {@code owner}, {@code repo} and {@code token} and may contain {@code branch}
     *                (the default branch without it), {@code folder} (the root without it) and {@code publicUrl} (the
     *                GitHub Pages address without it)
     * @return the new repository
     */
    private static ObjectNode connect(IpcRequest request) {
        String token = token(request);
        String owner = request.string("owner");
        String repo = request.string("repo");
        if (owner == null || repo == null) throw IpcException.badRequest("Invalid repository");
        JsonNode repository = verify(token, owner.strip(), repo.strip());
        String branch = request.string("branch");
        if (branch == null || branch.isBlank()) branch = repository.path("default_branch").asString("main");
        try {
            return describe(connections().add(repository.path("owner").path("login").asString(owner.strip()), repository.path("name").asString(repo.strip()),
                    branch.strip(), request.string("folder"), request.string("publicUrl"), token));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
    }

    /**
     * @param request the payload contains the repository {@code id} and the new {@code token}
     * @return the repository
     */
    private static ObjectNode setToken(IpcRequest request) {
        ZyndexConnections.Connection connection = connection(request);
        String token = token(request);
        verify(token, connection.owner(), connection.repo());
        connectionsSetToken(connection.id(), token);
        return describe(connection);
    }

    /**
     * Saves a token and forgets the open draft, which used the old one.
     *
     * @param id    the repository
     * @param token the token
     */
    private static void connectionsSetToken(String id, String token) {
        connections().setToken(id, token);
        ZyndexDraft draft = drafts.remove(id);
        if (draft != null) draft.discard();
    }

    /**
     * @param request the payload contains the repository {@code id}
     * @return {@code true} if it was removed; nothing in the repository changes
     */
    private static boolean disconnect(IpcRequest request) {
        String id = request.string("id");
        ZyndexDraft draft = drafts.remove(id == null ? "" : id);
        if (draft != null) draft.discard();
        return connections().remove(id);
    }

    /**
     * @param request the payload contains the repository {@code id}
     * @return the repository
     * @throws IpcException with status {@code 404} if it is unknown
     */
    private static ZyndexConnections.Connection connection(IpcRequest request) {
        ZyndexConnections.Connection connection = connections().get(request.string("id"));
        if (connection == null) throw IpcException.notFound("Unknown repository");
        return connection;
    }

    /**
     * @param request the payload contains the repository {@code id} and may contain {@code reload}
     * @return the draft, loaded if it isn't open or {@code reload} is {@code true}
     */
    private static ZyndexDraft draft(IpcRequest request) {
        ZyndexConnections.Connection connection = connection(request);
        ZyndexDraft draft = drafts.get(connection.id());
        if (draft != null && !request.bool("reload", false)) return draft;
        String token = connections().token(connection.id());
        if (token == null) throw new IpcException(401, "No token saved");
        try {
            ZyndexDraft loaded = ZyndexDraft.load(connection, new GitHubClient(token), System::currentTimeMillis);
            ZyndexDraft old = drafts.put(connection.id(), loaded);
            if (old != null) old.discard();
            return loaded;
        } catch (IOException e) {
            throw failure(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param draft a draft
     * @return what the window shows: the repository and the draft
     */
    private static ObjectNode state(ZyndexDraft draft) {
        ObjectNode state = draft.state();
        state.set("connection", describe(draft.connection()));
        return state;
    }

    /**
     * @param request the payload contains the repository {@code id} and may contain {@code reload}, {@code true} to load
     *                the index from GitHub again and drop the changes
     * @return the state of the draft
     */
    private static ObjectNode open(IpcRequest request) {
        return state(draft(request));
    }

    /**
     * @param request the payload contains the repository {@code id}
     * @return the state after loading the index again; the changes are dropped
     */
    private static ObjectNode discard(IpcRequest request) {
        ZyndexConnections.Connection connection = connection(request);
        ZyndexDraft draft = drafts.remove(connection.id());
        if (draft != null) draft.discard();
        return state(draft(request));
    }

    /**
     * A change of a draft.
     */
    @FunctionalInterface
    private interface Change {

        /**
         * @param draft the draft
         * @throws IllegalArgumentException if a value is invalid
         */
        void apply(ZyndexDraft draft);
    }

    /**
     * @param request the payload contains the repository {@code id} and the values of the change
     * @param change  the change
     * @return the state of the draft
     * @throws IpcException with status {@code 400} for invalid values
     */
    private static ObjectNode change(IpcRequest request, Change change) {
        ZyndexDraft draft = draft(request);
        try {
            change.apply(draft);
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
        return state(draft);
    }

    /**
     * Adds a version to a project, creating the project if it doesn't exist. The pack comes from a library instance
     * (exported as {@code .nexpack}) or from a file the user chooses.
     *
     * @param request the payload contains the repository {@code id}, the {@code project}, the {@code channel}
     *                ({@code release}, {@code beta} or {@code alpha}) and may contain {@code changelog}, {@code title}
     *                (for a new project) and {@code instance}; without an instance a file dialog asks for the pack
     * @return the state of the draft and the new {@code version}, {@code null} if the dialog was cancelled
     */
    private static ObjectNode addVersion(IpcRequest request) {
        ZyndexDraft draft = draft(request);
        Path folder = Main.getAppDirectory().resolve("cache").resolve("zyndex-manager");
        Path pack = folder.resolve(UUID.randomUUID() + ".nexpack");
        try {
            Files.createDirectories(folder);
            String instanceId = request.string("instance");
            if (instanceId != null) {
                LocalInstance instance = Main.getNEXApp().getInstances().get(instanceId);
                if (instance == null) throw IpcException.notFound("Instance not found");
                new PackExporter(ContentCommands.manager().cache()).export(instance, PackCommands.loaderVersion(instance), PackExporter.Format.NEXPACK, pack, null);
            } else {
                WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
                NativeFileDialog.Result chosen = NativeFileDialog.open(new NativeFileDialog.Options("Choose a modpack", "NEX packs", List.of("nexpack"), null, null), window.getWebview());
                if (!chosen.available()) throw IpcException.unavailable("File dialog unavailable");
                if (chosen.cancelled()) return null;
                Files.copy(chosen.path(), pack, StandardCopyOption.REPLACE_EXISTING);
            }
            String version = draft.addVersion(request.string("project"), request.string("title"), pack, request.string("channel"), request.string("changelog"));
            return state(draft).put("version", version);
        } catch (IllegalArgumentException e) {
            deleteQuietly(pack);
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            deleteQuietly(pack);
            LOGGER.warn("The version couldn't be added: " + e.getMessage());
            throw IpcException.unprocessable(e.getMessage());
        } catch (InterruptedException e) {
            deleteQuietly(pack);
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        } catch (RuntimeException e) {
            deleteQuietly(pack);
            throw e;
        }
    }

    /**
     * @param file a temporary file
     */
    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.debug("Couldn't delete " + file.getFileName());
        }
    }

    /**
     * Uploads the packs and writes everything with one commit.
     *
     * @param request the payload contains the repository {@code id} and may contain the commit {@code message}
     * @return the state of the draft and {@code published} with the commit, the uploaded packs and the written files
     */
    private static ObjectNode publish(IpcRequest request) {
        ZyndexDraft draft = draft(request);
        try {
            ZyndexDraft.Published published = draft.publish(request.string("message"));
            LOGGER.info("Published the Zyndex of " + draft.connection().owner() + "/" + draft.connection().repo() + ": " + published.uploaded()
                    + " packs, " + published.files() + " files");
            ObjectNode state = state(draft);
            state.set("published", Json.mapper().valueToTree(published));
            return state;
        } catch (IOException e) {
            LOGGER.warn("The Zyndex couldn't be published: " + e.getMessage());
            throw failure(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param e a failed request
     * @return the error for the window: {@code 401} for a rejected token, {@code 403} without rights, {@code 404} for a
     * missing repository or branch, {@code 409} if the branch changed, {@code 502} otherwise
     */
    private static IpcException failure(IOException e) {
        if (e instanceof GitHubClient.GitHubException github) {
            return switch (github.status()) {
                case 401 -> new IpcException(401, "GitHub rejected the token");
                case 403 -> new IpcException(403, "The token has no access");
                case 404 -> IpcException.notFound("Not found on GitHub");
                case 409, 422 -> IpcException.conflict("The branch changed, load the index again");
                default -> new IpcException(502, github.getMessage());
            };
        }
        return new IpcException(502, e.getMessage() == null ? "GitHub couldn't be reached" : e.getMessage());
    }
}
