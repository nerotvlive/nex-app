package com.zyneonstudios.apex.nexapp.app;

import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Tells the GraalVM native image build about resources and JSON types that are only used dynamically. Spring's ahead
 * of time processing turns these hints into reachability metadata. On the JVM they have no effect.
 * <p>
 * Calls into native code (jauri, the secret stores, Discord) are not covered here, they are collected with the tracing
 * agent, see the {@code nativeTrace} Gradle task.
 */
public class NativeRuntimeHints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        hints.resources()
                .registerPattern("bootstrap.properties")
                .registerPattern("icon.png")
                .registerPattern("icon.ico")
                .registerPattern("icon.svg")
                .registerPattern("static/**");
        new BindingReflectionHintsRegistrar().registerReflectionHints(hints.reflection(),
                LogEntry.class,
                AccountManager.AccountInfo.class,
                ZyndexResource.class);
    }
}
