package com.zyneonstudios.apex.nexapp.ipc;

/**
 * A command of the {@link IpcRouter} that failed in an expected way. The status follows the HTTP status codes the local
 * API used before, so the frontend can tell the cases apart (for example {@code 404} for an unknown account or
 * {@code 422} for an incompatible file). The message reaches the page, so it must not contain secrets.
 */
public class IpcException extends RuntimeException {

    /** The HTTP-like status of the failure. */
    private final int status;

    /**
     * Creates a failure.
     *
     * @param status  the HTTP-like status, for example {@code 404}
     * @param message the message for the page
     */
    public IpcException(int status, String message) {
        super(message, null, false, false);
        this.status = status;
    }

    /**
     * @return the HTTP-like status of the failure
     */
    public int status() {
        return status;
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 400}, the request was invalid
     */
    public static IpcException badRequest(String message) {
        return new IpcException(400, message);
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 404}, the target doesn't exist
     */
    public static IpcException notFound(String message) {
        return new IpcException(404, message);
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 409}, the state changed or doesn't allow the command
     */
    public static IpcException conflict(String message) {
        return new IpcException(409, message);
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 422}, the input was understood but can't be used
     */
    public static IpcException unprocessable(String message) {
        return new IpcException(422, message);
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 500}, the backend failed
     */
    public static IpcException internal(String message) {
        return new IpcException(500, message);
    }

    /**
     * @param message the message for the page
     * @return a failure with status {@code 503}, the needed service isn't ready yet
     */
    public static IpcException unavailable(String message) {
        return new IpcException(503, message);
    }
}
