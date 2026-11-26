package com.zyneonstudios.apex.nexapp.data;

public interface EditableStorage extends Storage {

    boolean set(String var1, Object var2);
    boolean ensure(String var1, Object var2);
    boolean delete(String var1);
}
