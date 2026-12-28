package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;

/**
 * Registers the built-in commands of the app.
 */
public final class IpcCommands {

    /** Not instantiable. */
    private IpcCommands() {
    }

    /**
     * Registers every built-in command. Call it once after the application was launched, because some command groups
     * restore their state (for example pending downloads) when they are created.
     *
     * @param router the router
     */
    public static void registerAll(IpcRouter router) {
        AppCommands.register(router);
        NotificationCommands.register(router);
        AuthCommands.register(router);
        SkinCommands.register(router);
        CurseforgeCommands.register(router);
        NexCommands.register(router);
        ZyndexManagerCommands.register(router);
        InstanceCommands.register(router);
        GameLogCommands.register(router);
        ContentCommands.register(router);
        PackCommands.register(router);
        NexApp3Commands.register(router);
        ShortcutCommands.register(router);
        DiscordCommands.register(router);
        MetricsCommands.register(router);
        MeasureCommands.register(router);
        JavaRuntimeCommands javaRuntimes = new JavaRuntimeCommands();
        javaRuntimes.register(router);
        DownloadCommands downloads = new DownloadCommands(javaRuntimes);
        downloads.register(router);
    }
}
