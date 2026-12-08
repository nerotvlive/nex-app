package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;

import java.util.Base64;
import java.util.Map;

/**
 * The command {@code skins.texture}: the skin texture of a player, loaded by the app from Mojang.
 */
public final class SkinCommands {

    /** Not instantiable. */
    private SkinCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("skins.texture", SkinCommands::texture);
    }

    /**
     * @param request the payload contains {@code uuid} or {@code username}
     * @return the PNG as Base64 in the field {@code png}
     * @throws IpcException with status {@code 404} if the player or skin is unknown
     */
    private static Map<String, String> texture(IpcRequest request) {
        byte[] png = SkinEditorBridge.playerTexture(request.string("uuid"), request.string("username"));
        if (png == null) {
            throw IpcException.notFound("No skin");
        }
        return Map.of("png", Base64.getEncoder().encodeToString(png));
    }
}
