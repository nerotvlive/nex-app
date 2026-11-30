package com.zyneonstudios.apex.nexapp.utils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;

public class FileGetter {
    public FileGetter() {
    }

    public static File downloadFile(String urlString, String path) {
        try {
            URL url = URI.create(urlString).toURL();
            HttpURLConnection connection = (HttpURLConnection)url.openConnection();
            int responseCode = connection.getResponseCode();
            if (responseCode == 200) {
                File outputFile = new File(path);
                try (InputStream inputStream = connection.getInputStream(); FileOutputStream outputStream = new FileOutputStream(outputFile)) {
                    inputStream.transferTo(outputStream);
                }
                return outputFile;
            }
        } catch (Exception e) {
            System.err.println("[UTILITIES] (FileGetter) Couldn't download file: " + e.getMessage());
        }

        return null;
    }

    public static File getResourceFile(String resourceString, Class<?> class_) {
        try {
            return new File(class_.getClassLoader().getResource(resourceString).getFile());
        } catch (Exception e) {
            System.err.println("[UTILITIES] (FileGetter) Couldn't get file from resources: " + e.getMessage());
            return null;
        }
    }
}
