package com.zyneonstudios.apex.nexapp.data;

/**
 * Read access to a hierarchical key value storage. Keys are paths separated by dots, like {@code settings.application.channel}.
 */
public interface Storage {

    /**
     * @param path the key path
     * @return the value or {@code null} if there is none
     */
    Object get(String path);
    /**
     * @param path the key path
     * @return {@code true} if the path has a value
     */
    boolean has(String path);
    /**
     * @param path the key path
     * @return the value as text or {@code null} if there is none
     */
    String getString(String path);
    /**
     * @param path the key path
     * @return the number or {@code null} if there is no number
     */
    Integer getInteger(String path);
    /**
     * @param path the key path
     * @return the number or {@code 0} if there is no number
     */
    int getInt(String path);
    /**
     * @param path the key path
     * @return the number or {@code null} if there is no number
     */
    Double getDouble(String path);
    /**
     * @param path the key path
     * @return the number or {@code 0} if there is no number
     */
    double getDoub(String path);
    /**
     * @param path the key path
     * @return the boolean or {@code null} if there is no boolean
     */
    Boolean getBoolean(String path);
    /**
     * @param path the key path
     * @return the boolean or {@code false} if there is no boolean
     */
    boolean getBool(String path);
}