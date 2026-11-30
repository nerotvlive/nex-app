package com.zyneonstudios.apex.nexapp.data;

public interface EditableStorage extends Storage {

    boolean set(String path, Object value);
    boolean ensure(String path, Object value);
    boolean delete(String path);
}
