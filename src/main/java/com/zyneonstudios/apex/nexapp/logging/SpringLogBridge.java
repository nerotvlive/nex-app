package com.zyneonstudios.apex.nexapp.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.LoggerFactory;

/**
 * Forwards warnings and errors of Spring and the libraries that log through SLF4J to the {@link Logger}, so they end
 * up in the log file, the history and the notifications. Spring prints them to the console itself.
 */
public final class SpringLogBridge extends AppenderBase<ILoggingEvent> {

    private SpringLogBridge() {
    }

    /**
     * Installs the bridge. Call it after Spring started, Spring configures the logging system again while it starts.
     */
    public static void install() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) return;
        ch.qos.logback.classic.Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        if (root.getAppender("nex-app") != null) return;
        SpringLogBridge bridge = new SpringLogBridge();
        bridge.setName("nex-app");
        bridge.setContext(context);
        bridge.start();
        root.addAppender(bridge);
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.WARN)) return;
        LogLevel level = event.getLevel().isGreaterOrEqual(Level.ERROR) ? LogLevel.ERROR : LogLevel.WARN;
        IThrowableProxy throwable = event.getThrowableProxy();
        Logger.dispatch(new LogEntry(event.getTimeStamp(), level, shortName(event.getLoggerName()), event.getFormattedMessage(),
                throwable == null ? null : ThrowableProxyUtil.asString(throwable)), false);
    }

    private static String shortName(String loggerName) {
        if (loggerName == null) return "Spring";
        int dot = loggerName.lastIndexOf('.');
        return dot >= 0 ? loggerName.substring(dot + 1) : loggerName;
    }
}
