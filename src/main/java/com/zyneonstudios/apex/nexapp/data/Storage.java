package com.zyneonstudios.apex.nexapp.data;

public interface Storage {

    Object get(String var1);
    boolean has(String var1);
    String getString(String var1);
    Integer getInteger(String var1);
    int getInt(String var1);
    Double getDouble(String var1);
    double getDoub(String var1);
    Boolean getBoolean(String var1);
    boolean getBool(String var1);
}