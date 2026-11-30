package com.zyneonstudios.apex.nexapp.data;

/** A {@link Storage} that can be changed. */
public interface EditableStorage extends Storage {

    /**
     * Sets a value, missing parent objects are created.
     *
     * @param path  the key path
     * @param value the value, converted to JSON
     * @return {@code true} if the value was saved
     */
    boolean set(String path, Object value);
    /**
     * Sets a value only if the path has no value yet.
     *
     * @param path  the key path
     * @param value the default value
     * @return {@code true} if the path already had a value
     */
    boolean ensure(String path, Object value);
    /**
     * Removes a value.
     *
     * @param path the key path
     * @return {@code true} if the value was removed or didn't exist
     */
    boolean delete(String path);
}
