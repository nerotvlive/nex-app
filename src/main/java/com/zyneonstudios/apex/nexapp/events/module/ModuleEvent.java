package com.zyneonstudios.apex.nexapp.events.module;

import com.zyneonstudios.apex.nexapp.events.Event;
import com.zyneonstudios.apex.nexapp.modules.AppModule;
import com.zyneonstudios.apex.nexapp.modules.ModuleLoader;

/** An event that belongs to a module. */
public interface ModuleEvent extends Event {

    /**
     * @return the module loader
     */
    default ModuleLoader moduleLoader() {
        return app().getModuleLoader();
    }

    /**
     * @return the module the event belongs to
     */
    AppModule module();
}