package com.zyneonstudios.apex.nexapp.modules;

import com.zyneonstudios.apex.nexapp.events.module.ModuleDisableEvent;
import com.zyneonstudios.apex.nexapp.events.module.ModuleEnableEvent;
import com.zyneonstudios.apex.nexapp.events.module.ModuleLoadEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.UUID;

/**
 * The {@code AppModule} class is an abstract base class for all modules within the NEX App.
 * It defines the essential properties and lifecycle methods that each module must implement.
 * Modules extend this class to provide their specific functionality and metadata.
 */
public abstract class AppModule {

    /** Registered module load events. */
    private final HashMap<UUID, ModuleLoadEvent> moduleLoadEvents = new HashMap<>();
    /** Registered module enable events. */
    private final HashMap<UUID, ModuleEnableEvent> moduleEnableEvents = new HashMap<>();
    /** Registered module disable events. */
    private final HashMap<UUID, ModuleDisableEvent> moduleDisableEvents = new HashMap<>();

    /**
     * Gets the unique identifier of the module.
     *
     * @return The module's ID.
     */
    public abstract String getModuleId();

    /**
     * Gets the human-readable name of the module.
     *
     * @return The module's name.
     */
    public abstract String getModuleName();

    /**
     * Gets the version of the module.
     *
     * @return The module's version.
     */
    public abstract String getModuleVersion();

    /**
     * Gets the owner of the module.
     *
     * @return The module's owner.
     */
    public abstract String getModuleOwner();

    /**
     * Gets the contributors of the module.
     *
     * @return An array of the module's contributors.
     */
    public abstract String[] getModuleContributors();

    /**
     * Called when the module is loaded.
     * This method is invoked after the module has been successfully read from its JAR file
     * and before it is activated.
     */
    public abstract ModuleLoadEvent load();

    /**
     * Called when the module is enabled.
     * This method is invoked when the module is activated and ready to function.
     */
    public abstract ModuleEnableEvent enable();

    /**
     * Called when the module is disabled.
     * This method is invoked when the module is deactivated and should release any resources it holds.
     */
    public abstract ModuleDisableEvent disable();

    /**
     * Gets all authors of the module, including the owner and contributors.
     *
     * @return An array of the module's authors.
     */
    public String[] getModuleAuthors() {
        ArrayList<String> authors = new ArrayList<>();
        authors.add(getModuleOwner());
        if (getModuleContributors() != null) {
            Collections.addAll(authors, getModuleContributors());
        }
        return authors.toArray(new String[0]);
    }

    /**
     * @param event runs after the module was loaded
     */
    public final void addLoadEvent(ModuleLoadEvent event) {
        moduleLoadEvents.put(event.uuid(), event);
    }

    /**
     * @param event runs after the module was enabled
     */
    public final void addEnableEvent(ModuleEnableEvent event) {
        moduleEnableEvents.put(event.uuid(), event);
    }

    /**
     * @param event runs after the module was disabled
     */
    public final void addDisableEvent(ModuleDisableEvent event) {
        moduleDisableEvents.put(event.uuid(), event);
    }

    /**
     * @return the registered disable events
     */
    public final ModuleDisableEvent[] disableEvents() {
        return moduleDisableEvents.values().toArray(new ModuleDisableEvent[0]);
    }

    /**
     * @return the registered enable events
     */
    public final ModuleEnableEvent[] enableEvents() {
        return moduleEnableEvents.values().toArray(new ModuleEnableEvent[0]);
    }

    /**
     * @return the registered load events
     */
    public final ModuleLoadEvent[] loadEvents() {
        return moduleLoadEvents.values().toArray(new ModuleLoadEvent[0]);
    }
}
