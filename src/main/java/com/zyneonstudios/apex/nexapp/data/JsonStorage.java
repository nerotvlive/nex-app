package com.zyneonstudios.apex.nexapp.data;

import com.google.gson.*;
import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

public class JsonStorage {

    private Gson gson;
    private File jsonFile;
    private String path;

    public JsonStorage(File file) {
        this.init(file);
    }

    public JsonStorage(String path) {
        File file = new File(path);
        this.init(file);
    }

    private void createEmptyJsonFile() {
        try {
            try (FileWriter writer = new FileWriter(this.jsonFile)) {
                JsonObject rootNode = new JsonObject();
                writer.write(this.gson.toJson(rootNode));
            }

        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void init(File file) {
        (new File(file.getParent())).mkdirs();
        this.gson = (new GsonBuilder()).setPrettyPrinting().create();
        this.jsonFile = file;
        if (!this.jsonFile.exists()) {
            this.createEmptyJsonFile();
        }

        this.path = URLDecoder.decode(file.getAbsolutePath(), StandardCharsets.UTF_8);
    }

    public File getJsonFile() {
        return this.jsonFile;
    }

    public String getPath() {
        return this.path;
    }

    public Gson getGson() {
        return this.gson;
    }

    public String getString(String path) {
        return this.get(path) != null ? this.get(path).toString() : null;
    }

    public int getInt(String path) {
        return this.getInteger(path);
    }

    public Integer getInteger(String path) {
        if (this.get(path) != null) {
            try {
                return (int) (double) this.getDouble(path);
            } catch (Exception var3) {
            }
        }
        return null;
    }

    public double getDoub(String path) {
        return this.getDouble(path);
    }

    public Double getDouble(String path) {
        if (this.get(path) != null) {
            try {
                return (Double)this.get(path);
            } catch (Exception var3) {
            }
        }

        return null;
    }

    public boolean getBool(String path) {
        return this.getBoolean(path);
    }

    public Boolean getBoolean(String path) {
        if (this.get(path) != null) {
            try {
                return (Boolean)this.get(path);
            } catch (Exception var3) {
            }
        }

        return null;
    }

    public boolean ensure(String path, Object value) {
        if (this.get(path) == null) {
            this.set(path, value);
            return false;
        } else {
            return true;
        }
    }

    public boolean set(String path, Object value) {
        try {
            JsonObject rootNode = JsonParser.parseReader(this.jsonFileReader()).getAsJsonObject();
            String[] parts = path.split("\\.");
            JsonObject currentNode = rootNode;

            for(int i = 0; i < parts.length - 1; ++i) {
                if (!currentNode.has(parts[i]) || !currentNode.get(parts[i]).isJsonObject()) {
                    currentNode.add(parts[i], new JsonObject());
                }

                currentNode = currentNode.getAsJsonObject(parts[i]);
            }

            JsonElement valueElement = this.gson.toJsonTree(value);
            currentNode.add(parts[parts.length - 1], valueElement);

            try (FileWriter writer = new FileWriter(this.jsonFile)) {
                writer.write(this.gson.toJson(rootNode));
            }

            return true;
        } catch (IOException var12) {
            return false;
        }
    }

    public Object get(String path) {
        try {
            JsonObject rootNode = JsonParser.parseReader(this.jsonFileReader()).getAsJsonObject();
            String[] parts = path.split("\\.");
            JsonElement currentNode = rootNode;

            for(String part : parts) {
                if (!currentNode.isJsonObject() || !currentNode.getAsJsonObject().has(part)) {
                    return null;
                }

                currentNode = currentNode.getAsJsonObject().get(part);
            }

            return this.gson.fromJson(currentNode, Object.class);
        } catch (IOException var9) {
            return null;
        }
    }

    public boolean delete(String path) {
        try {
            JsonObject rootNode = JsonParser.parseReader(this.jsonFileReader()).getAsJsonObject();
            String[] parts = path.split("\\.");
            JsonObject currentNode = rootNode;

            for(int i = 0; i < parts.length - 1; ++i) {
                if (!currentNode.isJsonObject() || !currentNode.getAsJsonObject().has(parts[i])) {
                    return true;
                }

                currentNode = currentNode.getAsJsonObject(parts[i]);
            }

            currentNode.getAsJsonObject().remove(parts[parts.length - 1]);

            try (FileWriter writer = new FileWriter(this.jsonFile)) {
                writer.write(this.gson.toJson(rootNode));
            }

            return true;
        } catch (IOException var10) {
            return false;
        }
    }

    public boolean has(String path) {
        return this.get(path) != null;
    }

    private FileReader jsonFileReader() throws FileNotFoundException {
        return new FileReader(this.jsonFile);
    }
}