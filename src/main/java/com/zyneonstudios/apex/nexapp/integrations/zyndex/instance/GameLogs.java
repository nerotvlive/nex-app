package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps the console output of the games in memory: one session per started game, the newest lines of each. Sessions
 * of ended games stay until a few newer ones ended, so the output of a crashed game can still be read.
 */
public final class GameLogs {

    /** The most lines kept per session; older ones are dropped. */
    static final int MAX_LINES = 10_000;

    /** The longest line kept, longer lines are cut. */
    static final int MAX_LINE_LENGTH = 4_000;

    /** How many ended sessions are kept per instance. */
    static final int MAX_ENDED = 3;

    /** The most lines one read returns. */
    static final int MAX_CHUNK = 2_000;

    /**
     * Creates logs without sessions.
     */
    public GameLogs() {
    }

    /**
     * A session as the page lists it.
     *
     * @param id       the session id
     * @param game     the number of the game, {@code 0} until the game runs
     * @param started  when it started in milliseconds
     * @param ended    when it ended in milliseconds, {@code null} while it runs
     * @param exitCode the exit code, {@code null} while it runs
     * @param lines    how many lines it has had
     */
    public record Session(String id, int game, long started, Long ended, Integer exitCode, long lines) {
    }

    /**
     * Lines of a session.
     *
     * @param lines   the lines
     * @param first   the number of the first returned line; earlier lines were dropped if it is greater than requested
     * @param next    the number to ask for next time
     * @param running {@code true} while the game runs
     */
    public record Chunk(List<String> lines, long first, long next, boolean running) {
    }

    /**
     * The lines of one game.
     */
    private static final class Buffer {

        /** The session id. */
        private final String id = UUID.randomUUID().toString();

        /** When the session started. */
        private final long started = System.currentTimeMillis();

        /** The kept lines. */
        private final ArrayDeque<String> lines = new ArrayDeque<>();

        /** The number of the first kept line. */
        private long first;

        /** The number of the next line. */
        private long next;

        /** The number of the game. */
        private int game;

        /** When the game ended, {@code null} while it runs. */
        private Long ended;

        /** The exit code, {@code null} while it runs. */
        private Integer exitCode;

        /**
         * Creates an empty buffer with a new id.
         */
        Buffer() {
        }

        /**
         * @return the session as the page lists it
         */
        private Session session() {
            return new Session(id, game, started, ended, exitCode, next);
        }
    }

    /** The sessions by instance id, oldest first. */
    private final Map<String, List<Buffer>> sessions = new HashMap<>();

    /**
     * Starts a session for a game that is about to start.
     *
     * @param instance the id of the instance
     * @return the session id
     */
    public synchronized String open(String instance) {
        Buffer buffer = new Buffer();
        sessions.computeIfAbsent(instance, _ -> new ArrayList<>()).add(buffer);
        return buffer.id;
    }

    /**
     * @param instance the id of the instance
     * @param session  the session id
     * @param game     the number the game got
     */
    public synchronized void numbered(String instance, String session, int game) {
        Buffer buffer = find(instance, session);
        if (buffer != null) buffer.game = game;
    }

    /**
     * Adds a line of the game output.
     *
     * @param instance the id of the instance
     * @param session  the session id
     * @param line     the line
     */
    public synchronized void add(String instance, String session, String line) {
        Buffer buffer = find(instance, session);
        if (buffer == null) return;
        String text = line.length() > MAX_LINE_LENGTH ? line.substring(0, MAX_LINE_LENGTH) + " …" : line;
        buffer.lines.addLast(text);
        buffer.next++;
        if (buffer.lines.size() > MAX_LINES) {
            buffer.lines.removeFirst();
            buffer.first++;
        }
    }

    /**
     * Ends a session; old ended sessions of the instance are dropped.
     *
     * @param instance the id of the instance
     * @param session  the session id
     * @param exitCode the exit code, {@code null} if the game never started
     */
    public synchronized void close(String instance, String session, Integer exitCode) {
        Buffer buffer = find(instance, session);
        if (buffer == null) return;
        buffer.ended = System.currentTimeMillis();
        buffer.exitCode = exitCode;
        List<Buffer> list = sessions.get(instance);
        int ended = 0;
        for (int index = list.size() - 1; index >= 0; index--) {
            if (list.get(index).ended != null && ++ended > MAX_ENDED) list.remove(index);
        }
    }

    /**
     * @param instance the id of the instance
     * @return its sessions, oldest first
     */
    public synchronized List<Session> sessions(String instance) {
        List<Session> list = new ArrayList<>();
        for (Buffer buffer : sessions.getOrDefault(instance, List.of())) {
            list.add(buffer.session());
        }
        return list;
    }

    /**
     * @param instance the id of the instance
     * @param session  the session id
     * @param after    the number of the first wanted line
     * @return up to {@link #MAX_CHUNK} lines from there, {@code null} if the session is gone
     */
    public synchronized Chunk read(String instance, String session, long after) {
        Buffer buffer = find(instance, session);
        if (buffer == null) return null;
        long start = Math.max(after, buffer.first);
        List<String> lines = new ArrayList<>();
        long number = buffer.first;
        Iterator<String> iterator = buffer.lines.iterator();
        while (iterator.hasNext() && lines.size() < MAX_CHUNK) {
            String line = iterator.next();
            if (number >= start) lines.add(line);
            number++;
        }
        return new Chunk(lines, start, start + lines.size(), buffer.ended == null);
    }

    /**
     * Forgets an ended session.
     *
     * @param instance the id of the instance
     * @param session  the session id
     */
    public synchronized void remove(String instance, String session) {
        List<Buffer> list = sessions.get(instance);
        if (list != null) list.removeIf(buffer -> buffer.id.equals(session) && buffer.ended != null);
    }

    /**
     * @param instance the id of the instance
     * @param session  the session id
     * @return the session, {@code null} if it is gone
     */
    private Buffer find(String instance, String session) {
        for (Buffer buffer : sessions.getOrDefault(instance, List.of())) {
            if (buffer.id.equals(session)) return buffer;
        }
        return null;
    }
}
