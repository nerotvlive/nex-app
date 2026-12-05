package com.zyneonstudios.apex.nexapp.minecraft;

/**
 * Receives the progress of an installation. Progress can be reported from several download threads at once.
 */
public interface InstallListener {

    /** A listener that ignores everything. */
    InstallListener NONE = new InstallListener() {
    };

    /**
     * Called when a new step of the installation starts.
     *
     * @param step a short English description of the step
     */
    default void onStep(String step) {
    }

    /**
     * Called while a step makes progress.
     *
     * @param done  the finished units of the current step
     * @param total all units of the current step
     */
    default void onProgress(long done, long total) {
    }
}
