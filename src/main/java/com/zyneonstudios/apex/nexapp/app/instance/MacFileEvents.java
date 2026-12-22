package com.zyneonstudios.apex.nexapp.app.instance;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * Receives the files macOS opens with the app, for example by a double click in the Finder.
 * <p>
 * macOS doesn't put these files on the command line, neither on the first start nor while the app runs: it sends an
 * "open documents" Apple Event ({@code kAEOpenDocuments}) to the running app instead. Without AWT nothing in the app
 * would answer it, so this class talks to the Objective-C runtime through the Foreign Function and Memory API. It
 * creates a small class at runtime whose methods are Java upcalls, registers an instance of it with the
 * {@code NSAppleEventManager} and registers it again when {@code NSApplication} has installed its own handlers
 * ({@code NSApplicationWillFinishLaunchingNotification}), because AppKit replaces handlers installed before that.
 * The Apple Event of the first start is sent after this notification, so it reaches this class as well.
 */
public final class MacFileEvents {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("MacFileEvents");

    /** The name of the Objective-C class created at runtime. */
    private static final String CLASS_NAME = "NEXAppFileEvents";

    /** The Apple Event class of the core events, the four characters {@code aevt}. */
    private static final int CORE_EVENT_CLASS = 0x61657674;

    /** The Apple Event that opens documents, the four characters {@code odoc}. */
    private static final int OPEN_DOCUMENTS = 0x6F646F63;

    /** The keyword of the direct parameter of an Apple Event, the four characters {@code ----}. */
    private static final int DIRECT_OBJECT = 0x2D2D2D2D;

    /** Receives the opened files, set by {@link #install}. */
    private static volatile Consumer<List<Path>> receiver;

    /** The handler object registered with the Apple Event manager, {@code null} before {@link #install}. */
    private static volatile MemorySegment handler;

    /**
     * Not to be instantiated.
     */
    private MacFileEvents() {
    }

    /**
     * Starts receiving opened files. Has to run on the first thread of the process before the Cocoa event loop starts,
     * does nothing on other systems.
     *
     * @param files receives the files of each Apple Event, on the thread of the event loop
     * @return {@code true} if the handler is installed
     */
    public static synchronized boolean install(Consumer<List<Path>> files) {
        if (!OperatingSystem.isMacOS() || handler != null) {
            return false;
        }
        receiver = files;
        try {
            MemorySegment eventClass = Native.objcClass(CLASS_NAME);
            if (Native.isNull(eventClass)) {
                eventClass = Native.createClass();
            }
            MemorySegment instance = Native.send(Native.send(eventClass, Native.sel("alloc")), Native.sel("init"));
            Native.send(Native.objcClass("NSApplication"), Native.sel("sharedApplication"));
            handler = instance;
            register(instance);
            MemorySegment center = Native.send(Native.objcClass("NSNotificationCenter"), Native.sel("defaultCenter"));
            Native.ADD_OBSERVER.invokeExact(center, Native.sel("addObserver:selector:name:object:"), instance,
                    Native.sel("nexWillFinishLaunching:"), Native.nsString("NSApplicationWillFinishLaunchingNotification"), MemorySegment.NULL);
            LOGGER.debug("Listening for files opened by macOS");
            return true;
        } catch (Throwable e) {
            LOGGER.warn("Files opened by macOS can't be received: " + e.getMessage());
            return false;
        }
    }

    /**
     * Registers the handler object for the "open documents" Apple Event.
     *
     * @param instance the handler object
     * @throws Throwable if the Objective-C runtime fails
     */
    private static void register(MemorySegment instance) throws Throwable {
        MemorySegment manager = Native.send(Native.objcClass("NSAppleEventManager"), Native.sel("sharedAppleEventManager"));
        Native.SET_EVENT_HANDLER.invokeExact(manager, Native.sel("setEventHandler:andSelector:forEventClass:andEventID:"), instance,
                Native.sel("nexOpenDocuments:withReplyEvent:"), CORE_EVENT_CLASS, OPEN_DOCUMENTS);
    }

    /**
     * Called by AppKit when the application is about to finish launching, after it installed its own Apple Event
     * handlers: installs the handler again.
     *
     * @param self         the handler object
     * @param command      the selector
     * @param notification the notification
     */
    private static void onWillFinishLaunching(MemorySegment self, MemorySegment command, MemorySegment notification) {
        try {
            register(self);
        } catch (Throwable e) {
            LOGGER.warn("The handler for files opened by macOS couldn't be installed again: " + e.getMessage());
        }
    }

    /**
     * Called by the Apple Event manager for an "open documents" event: reads the files and hands them over.
     *
     * @param self    the handler object
     * @param command the selector
     * @param event   the Apple Event, an {@code NSAppleEventDescriptor}
     * @param reply   the reply event
     */
    private static void onOpenDocuments(MemorySegment self, MemorySegment command, MemorySegment event, MemorySegment reply) {
        try {
            List<Path> files = new ArrayList<>();
            MemorySegment list = (MemorySegment) Native.SEND_INT.invokeExact(event, Native.sel("paramDescriptorForKeyword:"), DIRECT_OBJECT);
            if (!Native.isNull(list)) {
                long count = (long) Native.SEND_RETURN_LONG.invokeExact(list, Native.sel("numberOfItems"));
                if (count <= 0) {
                    addFile(list, files);
                }
                for (long index = 1; index <= count; index++) {
                    addFile((MemorySegment) Native.SEND_LONG.invokeExact(list, Native.sel("descriptorAtIndex:"), index), files);
                }
            }
            Consumer<List<Path>> target = receiver;
            if (!files.isEmpty() && target != null) {
                target.accept(List.copyOf(files));
            }
        } catch (Throwable e) {
            LOGGER.warn("Files opened by macOS couldn't be read: " + e.getMessage());
        }
    }

    /**
     * @param descriptor an {@code NSAppleEventDescriptor} with a file
     * @param files      receives the path of the file, if it is one
     */
    private static void addFile(MemorySegment descriptor, List<Path> files) {
        if (Native.isNull(descriptor)) {
            return;
        }
        MemorySegment url = Native.send(descriptor, Native.sel("fileURLValue"));
        if (Native.isNull(url)) {
            return;
        }
        MemorySegment path = Native.send(url, Native.sel("path"));
        MemorySegment chars = Native.isNull(path) ? MemorySegment.NULL : Native.send(path, Native.sel("UTF8String"));
        if (!Native.isNull(chars)) {
            files.add(Path.of(chars.reinterpret(Integer.MAX_VALUE).getString(0)));
        }
    }

    /**
     * The functions of the Objective-C runtime, loaded on first use so other systems never look for them.
     */
    private static final class Native {

        /** Keeps the libraries, names and upcalls for as long as the app runs. */
        private static final Arena ARENA = Arena.global();

        /** The linker of the platform. */
        private static final Linker LINKER = Linker.nativeLinker();

        /** The Objective-C runtime. */
        private static final SymbolLookup OBJC = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", ARENA);

        /** AppKit, loaded before any class is looked up so {@code NSApplication} and {@code NSAppleEventManager} exist. */
        private static final SymbolLookup APPKIT = SymbolLookup.libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit", ARENA);

        /** {@code objc_getClass(name)}. */
        private static final MethodHandle GET_CLASS = function("objc_getClass", FunctionDescriptor.of(ADDRESS, ADDRESS));

        /** {@code sel_registerName(name)}. */
        private static final MethodHandle REGISTER_NAME = function("sel_registerName", FunctionDescriptor.of(ADDRESS, ADDRESS));

        /** {@code objc_allocateClassPair(superclass, name, extraBytes)}. */
        private static final MethodHandle ALLOCATE_CLASS = function("objc_allocateClassPair", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));

        /** {@code class_addMethod(class, selector, implementation, types)}, returns a {@code BOOL}. */
        private static final MethodHandle ADD_METHOD = function("class_addMethod", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

        /** {@code objc_registerClassPair(class)}. */
        private static final MethodHandle REGISTER_CLASS = function("objc_registerClassPair", FunctionDescriptor.ofVoid(ADDRESS));

        /** The address of {@code objc_msgSend}, called with a fixed signature for each kind of message. */
        private static final MemorySegment MSG_SEND = OBJC.find("objc_msgSend").orElseThrow();

        /** A message without arguments that returns an object. */
        private static final MethodHandle SEND = message(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));

        /** A message with an object or pointer argument that returns an object. */
        private static final MethodHandle SEND_OBJECT = message(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));

        /** A message with a 32 bit argument that returns an object. */
        private static final MethodHandle SEND_INT = message(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));

        /** A message with a 64 bit argument that returns an object. */
        private static final MethodHandle SEND_LONG = message(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));

        /** A message without arguments that returns a 64 bit number. */
        private static final MethodHandle SEND_RETURN_LONG = message(FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS));

        /** {@code setEventHandler:andSelector:forEventClass:andEventID:}. */
        private static final MethodHandle SET_EVENT_HANDLER = message(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));

        /** {@code addObserver:selector:name:object:}. */
        private static final MethodHandle ADD_OBSERVER = message(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

        /**
         * Not to be instantiated.
         */
        private Native() {
        }

        /**
         * @param name       the name of a function of the Objective-C runtime
         * @param descriptor its signature
         * @return a handle that calls it
         */
        private static MethodHandle function(String name, FunctionDescriptor descriptor) {
            return LINKER.downcallHandle(OBJC.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), descriptor);
        }

        /**
         * @param descriptor the signature of a message, receiver and selector first
         * @return a handle that sends it with {@code objc_msgSend}
         */
        private static MethodHandle message(FunctionDescriptor descriptor) {
            return LINKER.downcallHandle(MSG_SEND, descriptor);
        }

        /**
         * @param segment an address
         * @return {@code true} for {@code nil} or {@code NULL}
         */
        private static boolean isNull(MemorySegment segment) {
            return segment == null || segment.address() == 0;
        }

        /**
         * @param name the name of a class
         * @return the class, {@code nil} if there is none
         */
        private static MemorySegment objcClass(String name) {
            try {
                return (MemorySegment) GET_CLASS.invokeExact(ARENA.allocateFrom(name));
            } catch (Throwable e) {
                throw new IllegalStateException("objc_getClass failed for " + name, e);
            }
        }

        /**
         * @param name the name of a selector
         * @return the selector
         */
        private static MemorySegment sel(String name) {
            try {
                return (MemorySegment) REGISTER_NAME.invokeExact(ARENA.allocateFrom(name));
            } catch (Throwable e) {
                throw new IllegalStateException("sel_registerName failed for " + name, e);
            }
        }

        /**
         * @param receiver the object or class
         * @param selector the selector of a message without arguments
         * @return what the message returns
         */
        private static MemorySegment send(MemorySegment receiver, MemorySegment selector) {
            try {
                return (MemorySegment) SEND.invokeExact(receiver, selector);
            } catch (Throwable e) {
                throw new IllegalStateException("objc_msgSend failed", e);
            }
        }

        /**
         * @param text a text
         * @return a new {@code NSString} with it
         * @throws Throwable if the Objective-C runtime fails
         */
        private static MemorySegment nsString(String text) throws Throwable {
            return (MemorySegment) SEND_OBJECT.invokeExact(objcClass("NSString"), sel("stringWithUTF8String:"), ARENA.allocateFrom(text));
        }

        /**
         * Creates the handler class with the Java upcalls as methods.
         *
         * @return the class
         * @throws Throwable if the Objective-C runtime fails
         */
        private static MemorySegment createClass() throws Throwable {
            MemorySegment created = (MemorySegment) ALLOCATE_CLASS.invokeExact(objcClass("NSObject"), ARENA.allocateFrom(CLASS_NAME), 0L);
            if (isNull(created)) {
                throw new IllegalStateException("The class " + CLASS_NAME + " couldn't be created");
            }
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MemorySegment open = LINKER.upcallStub(lookup.findStatic(MacFileEvents.class, "onOpenDocuments",
                    MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class)),
                    FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS), ARENA);
            MemorySegment launching = LINKER.upcallStub(lookup.findStatic(MacFileEvents.class, "onWillFinishLaunching",
                    MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class, MemorySegment.class)),
                    FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS), ARENA);
            byte addedOpen = (byte) ADD_METHOD.invokeExact(created, sel("nexOpenDocuments:withReplyEvent:"), open, ARENA.allocateFrom("v@:@@"));
            byte addedLaunching = (byte) ADD_METHOD.invokeExact(created, sel("nexWillFinishLaunching:"), launching, ARENA.allocateFrom("v@:@"));
            if (addedOpen == 0 || addedLaunching == 0) {
                throw new IllegalStateException("The methods of " + CLASS_NAME + " couldn't be added");
            }
            REGISTER_CLASS.invokeExact(created);
            return created;
        }
    }
}
