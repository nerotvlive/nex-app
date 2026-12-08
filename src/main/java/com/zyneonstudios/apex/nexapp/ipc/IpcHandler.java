package com.zyneonstudios.apex.nexapp.ipc;

/**
 * The handler of one command of the {@link IpcRouter}.
 */
@FunctionalInterface
public interface IpcHandler {

    /**
     * Executes the command. Handlers run outside the UI thread and may block.
     *
     * @param request the request with the payload and the calling window
     * @return the result, serialized to JSON with the shared mapper; {@code null} becomes JSON {@code null}
     * @throws Exception if the command failed; an {@link IpcException} keeps its status and message, other
     *                   exceptions reach the page as status {@code 500} without details
     */
    Object handle(IpcRequest request) throws Exception;
}
