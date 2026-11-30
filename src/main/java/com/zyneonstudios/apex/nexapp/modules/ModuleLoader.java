package com.zyneonstudios.apex.nexapp.modules;

import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.events.module.ModuleDisableEvent;
import com.zyneonstudios.apex.nexapp.events.module.ModuleEnableEvent;
import com.zyneonstudios.apex.nexapp.events.module.ModuleLoadEvent;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.NativeImage;
import tools.jackson.databind.JsonNode;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import java.util.HashMap;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * The {@code ModuleLoader} class is responsible for loading, managing, and unloading modules within the NEX App.
 * It handles reading module information from JAR files, instantiating module classes, and managing their lifecycle.
 * It also provides methods to activate and deactivate modules.
 */
public class ModuleLoader {

    private static final Logger LOGGER = Logger.get("Modules");

    // Map to store loaded modules, keyed by their unique ID.
    private final HashMap<String, AppModule> modules = new HashMap<>();

    // Map to store the paths of module JAR files, keyed by module ID.
    private final HashMap<String, String> moduleJars = new HashMap<>();

    /**
     * Constructor for the ModuleLoader.
     *
     * @param application The main NexusApplication instance.
     */
    public ModuleLoader(NEXApp application) {
        // Check for modules marked for uninstallation and delete them.

    }

    /**
     * Gets a collection of all loaded Nexus modules.
     *
     * @return A collection of NexusModule instances.
     */
    public Collection<AppModule> getNexusModules() {
        return modules.values();
    }

    /**
     * Gets a map of all loaded Nexus modules, keyed by their IDs.
     *
     * @return A map of module IDs to NexusModule instances.
     */
    public HashMap<String, AppModule> getNexusModulesById() {
        return modules;
    }

    /**
     * Gets a set of all loaded Nexus module IDs.
     *
     * @return A set of module IDs.
     */
    public Set<String> getNexusModuleIds() {
        return modules.keySet();
    }

    /**
     * Reads module information from a JAR file.
     *
     * @param moduleJar The JAR file containing the module.
     * @return The NexusModule instance if successful, null otherwise.
     */
    public AppModule readModule(File moduleJar) {
        if (NativeImage.isNative()) {
            LOGGER.warn("Modules are not available in the native build, skipping " + moduleJar.getPath());
            return null;
        }
        try {
            String mainPath;
            String id;

            // Read module information from nexapp-module.json within the JAR.
            try (JarFile jarFile = new JarFile(moduleJar)) {
                JarEntry entry = jarFile.getJarEntry("nexapp-module.json");

                if (entry == null) {
                    LOGGER.warn("nexapp-module.json not found in " + moduleJar.getPath());
                    return null;
                }

                try (InputStream is = jarFile.getInputStream(entry)) {
                    JsonNode rootNode = Json.mapper().readTree(is);
                    JsonNode firstModule = rootNode.get("modules").get(0);

                    mainPath = firstModule.get("main").asString();
                    id = firstModule.get("id").asString();
                }

                // Check if a module with the same ID is already loaded.
                if (moduleJars.containsKey(id)) {
                    LOGGER.warn("Module with ID '" + id + "' is already loaded. Skipping duplicate.");
                    return null;
                }
            } catch (Exception e) {
                LOGGER.warn("Couldn't read module JSON from " + moduleJar.getPath() + ": " + e.getMessage());
                return null;
            }

            // Load the module class using a URLClassLoader.
            URLClassLoader classLoader = new URLClassLoader(new URL[]{moduleJar.toURI().toURL()});
            Class<?> moduleClass = classLoader.loadClass(mainPath);
            Constructor<?> constructor = moduleClass.getConstructor();
            AppModule module = (AppModule) constructor.newInstance();

            // Validate the module ID and store the module path.
            if (id.equals(module.getModuleId())) {
                moduleJars.put(id, moduleJar.getAbsolutePath().replace("\\", "/"));
                return module;
            } else {
                LOGGER.warn("Module ID mismatch in " + moduleJar.getPath() + ". Expected: " + id + ", Found: " + module.getModuleId());
            }
        } catch (Exception e) {
            LOGGER.warn("Couldn't read module " + moduleJar.getPath() + ": " + e.getMessage());
        }
        return null;
    }

    /**
     * Loads a module into the application.
     *
     * @param module The NexusModule instance to load.
     */
    public void loadModule(AppModule module) {
        // Check if a module with the same ID is already loaded.
        if (!modules.containsKey(module.getModuleId())) {
            LOGGER.info("Loading module " + module.getModuleId() + " v" + module.getModuleVersion() + " by " + module.getModuleOwner() + "...");
            modules.put(module.getModuleId(), module);
            if(module.load().execute()) {
                for(ModuleLoadEvent event : module.loadEvents()) {
                    event.execute();
                }
                LOGGER.info("Module " + module.getModuleId() + " loaded successfully.");
            } else {
                LOGGER.error("Module " + module.getModuleId() + " failed to load.");
            }
        } else {
            LOGGER.warn("Module with ID '" + module.getModuleId() + "' is already loaded. Skipping.");
        }
    }

    /**
     * Activates all loaded modules.
     */
    public void activateModules() {
        for (AppModule module : modules.values()) {
            if(module.enable().execute()) {
                for(ModuleEnableEvent event : module.enableEvents()) {
                    event.execute();
                }
                LOGGER.info("Module " + module.getModuleId() + " activated successfully.");
            } else {
                LOGGER.error("Module " + module.getModuleId() + " failed to activate.");
            }
        }
    }

    /**
     * Deactivates all loaded modules.
     */
    public void deactivateModules() {
        for (AppModule module : modules.values()) {
            if(module.disable().execute()) {
                for(ModuleDisableEvent event : module.disableEvents()) {
                    event.execute();
                }
                LOGGER.info("Module " + module.getModuleId() + " deactivated successfully.");
            } else {
                LOGGER.error("Module " + module.getModuleId() + " failed to deactivate.");
            }
        }
    }

    /**
     * Unloads a specific module.
     *
     * @param module The NexusModule instance to unload.
     */
    public void unloadModule(AppModule module) {
        modules.remove(module.getModuleId());
        moduleJars.remove(module.getModuleId());
    }

    /**
     * Unloads all loaded modules.
     */
    public void unloadModules() {
        modules.clear();
        moduleJars.clear();
        System.gc();
    }
}