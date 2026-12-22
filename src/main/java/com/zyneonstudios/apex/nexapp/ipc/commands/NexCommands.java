package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.nex.RemoteZyndex;
import com.zyneonstudios.apex.nexapp.integrations.nex.ZyndexSources;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.List;

/**
 * The commands of the Zyndex 2 indexes the search reads: NEX, the index of the NEX App, and the indexes the user added.
 * {@code nex.index} and {@code nex.project} read an index ({@code source} {@code nex} or the id of an added one),
 * {@code nex.sources}, {@code nex.addSource}, {@code nex.changeSource} and {@code nex.removeSource} manage the added
 * ones.
 */
final class NexCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("NEX");

    /** The longest id of a project that is accepted. */
    private static final int MAX_ID = 128;

    /**
     * Only static methods.
     */
    private NexCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("nex.index", NexCommands::index);
        router.register("nex.project", NexCommands::project);
        router.register("nex.sources", _ -> ContentPlatforms.zyndexSources().list());
        router.register("nex.addSource", NexCommands::addSource);
        router.register("nex.changeSource", NexCommands::changeSource);
        router.register("nex.removeSource", NexCommands::removeSource);
    }

    /**
     * @param request the payload may contain {@code source}, {@code nex} without it
     * @return the reader of the source
     * @throws IpcException with status {@code 404} for an unknown source
     */
    private static RemoteZyndex reader(IpcRequest request) {
        String source = request.string("source");
        RemoteZyndex reader = ContentPlatforms.zyndex(source == null ? ContentPlatforms.NEX : source);
        if (reader == null) throw IpcException.notFound("Unknown search source");
        return reader;
    }

    /**
     * @param request the payload may contain {@code source} and {@code force}, {@code true} to ask the server even if
     *                the index is fresh
     * @return the index
     * @throws IpcException with status {@code 404} for an unknown source and {@code 503} if it can't be loaded
     */
    private static ObjectNode index(IpcRequest request) {
        RemoteZyndex reader = reader(request);
        try {
            return reader.index(request.bool("force", false));
        } catch (IOException e) {
            LOGGER.warn("The index " + reader.indexUrl() + " couldn't be loaded: " + e.getMessage());
            throw IpcException.unavailable("The index couldn't be loaded");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains the {@code id} or slug of the project and may contain {@code source}
     * @return the project file with its versions
     * @throws IpcException with status {@code 400} for an invalid id, {@code 404} for an unknown source or project and
     *                      {@code 503} if it can't be loaded
     */
    private static ObjectNode project(IpcRequest request) {
        String id = request.string("id");
        if (id == null || id.isBlank() || id.length() > MAX_ID) throw IpcException.badRequest("Invalid id");
        RemoteZyndex reader = reader(request);
        try {
            ObjectNode project = reader.project(id);
            if (project == null) throw IpcException.notFound("Unknown project");
            return project;
        } catch (IOException e) {
            LOGGER.warn("The project " + id + " of " + reader.indexUrl() + " couldn't be loaded: " + e.getMessage());
            throw IpcException.unavailable("The project couldn't be loaded");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * Adds an index as search source after loading it once.
     *
     * @param request the payload contains the {@code url} of {@code index.json} and the {@code color} ({@code #rrggbb})
     *                and may contain a {@code name}, the title of the index without it
     * @return the new source
     * @throws IpcException with status {@code 400} for invalid values or a known index and {@code 422} if the address
     *                      is no Zyndex 2 index
     */
    private static ZyndexSources.Source addSource(IpcRequest request) {
        try {
            return ContentPlatforms.zyndexSources().add(request.string("name"), request.string("color"), request.string("url"), List.of(ContentPlatforms.NEX_URL));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.warn("The index " + request.string("url") + " couldn't be added: " + e.getMessage());
            throw IpcException.unprocessable("The address is no Zyndex 2 index");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains the source {@code id}, the new {@code name} and {@code color}
     * @return the changed source
     * @throws IpcException with status {@code 400} for invalid values and {@code 404} for an unknown source
     */
    private static ZyndexSources.Source changeSource(IpcRequest request) {
        try {
            ZyndexSources.Source source = ContentPlatforms.zyndexSources().change(request.string("id"), request.string("name"), request.string("color"));
            if (source == null) throw IpcException.notFound("Unknown search source");
            return source;
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
    }

    /**
     * @param request the payload contains the source {@code id}
     * @return {@code true} if it was removed
     */
    private static boolean removeSource(IpcRequest request) {
        return ContentPlatforms.zyndexSources().remove(request.string("id"));
    }
}
