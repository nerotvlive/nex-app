package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads and changes the profiles in the {@code app.db} of the Modrinth App. Reading opens the database read-only, so
 * the running app isn't disturbed.
 */
final class ModrinthAppDatabase {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ModrinthAppDatabase");

    /** How long a change waits for the database if the Modrinth App uses it, in milliseconds. */
    private static final int BUSY_TIMEOUT = 3000;

    /**
     * A profile of the Modrinth App.
     *
     * @param path             the folder name of the profile in {@code profiles}
     * @param name             the name
     * @param iconPath         the file of the icon, {@code null} without one
     * @param gameVersion      the Minecraft version, {@code null} if unknown
     * @param loader           the mod loader as the app names it, for example {@code fabric}
     * @param loaderVersion    the version of the mod loader, {@code null} if unknown
     * @param linkedProjectId  the Modrinth modpack it was installed from, {@code null} if none
     * @param linkedVersionId  the installed version of that modpack, {@code null} if none
     * @param lastPlayed       when it was last played in milliseconds, {@code null} if never
     */
    record Profile(String path, String name, String iconPath, String gameVersion, String loader, String loaderVersion,
                   String linkedProjectId, String linkedVersionId, Long lastPlayed) {
    }

    /**
     * Not to be instantiated.
     */
    private ModrinthAppDatabase() {
    }

    /**
     * @param database the {@code app.db}
     * @return its profiles, empty if it can't be read
     */
    static List<Profile> profiles(Path database) {
        List<Profile> profiles = new ArrayList<>();
        if (!Files.isRegularFile(database)) return profiles;
        try (Connection connection = readOnly().createConnection("jdbc:sqlite:" + database.toAbsolutePath());
             PreparedStatement statement = connection.prepareStatement(hasTable(connection, "instances") ? INSTANCES_QUERY : "SELECT * FROM profiles");
             ResultSet rows = statement.executeQuery()) {
            Map<String, Integer> columns = columns(rows.getMetaData());
            while (rows.next()) {
                String path = text(rows, columns, "path");
                if (path == null) continue;
                profiles.add(new Profile(path, text(rows, columns, "name"), text(rows, columns, "icon_path"),
                        text(rows, columns, "game_version"), text(rows, columns, "mod_loader"),
                        text(rows, columns, "mod_loader_version"), text(rows, columns, "linked_project_id"),
                        text(rows, columns, "linked_version_id"), time(rows, columns, "last_played")));
            }
        } catch (SQLException | RuntimeException | LinkageError e) {
            LOGGER.warn("The Modrinth App database " + database + " couldn't be read: " + e);
        }
        return profiles;
    }

    /**
     * Removes a profile from the database, after its folder was moved away.
     *
     * @param database the {@code app.db}
     * @param path     the folder name of the profile
     * @throws IOException if the database can't be changed, for example while the Modrinth App uses it
     */
    static void remove(Path database, String path) throws IOException {
        SQLiteConfig config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setBusyTimeout(BUSY_TIMEOUT);
        try (Connection connection = config.createConnection("jdbc:sqlite:" + database.toAbsolutePath())) {
            boolean current = hasTable(connection, "instances");
            if (current && hasTable(connection, "install_jobs")) {
                try (PreparedStatement jobs = connection.prepareStatement(
                        "DELETE FROM install_jobs WHERE instance_id IN (SELECT id FROM instances WHERE path = ?)")) {
                    jobs.setString(1, path);
                    jobs.executeUpdate();
                } catch (SQLException e) {
                    LOGGER.debug("The install jobs of the Modrinth App weren't removed: " + e.getMessage());
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(current
                    ? "DELETE FROM instances WHERE path = ?" : "DELETE FROM profiles WHERE path = ?")) {
                statement.setString(1, path);
                statement.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IOException("The Modrinth App database couldn't be changed, close the Modrinth App and try again", e);
        }
    }

    /**
     * The profiles of current versions of the Modrinth App: the instance with the values of its applied content set and
     * the modpack it is linked to, with the column names of the old {@code profiles} table.
     */
    private static final String INSTANCES_QUERY = """
            SELECT i.path AS path, i.name AS name, i.icon_path AS icon_path, i.last_played AS last_played,
                   s.game_version AS game_version, s.loader AS mod_loader, s.loader_version AS mod_loader_version,
                   l.modrinth_project_id AS linked_project_id, l.modrinth_version_id AS linked_version_id
            FROM instances i
            LEFT JOIN instance_content_sets s ON s.id = i.applied_content_set_id
            LEFT JOIN instance_links l ON l.instance_id = i.id AND l.link_kind = 'modrinth_modpack'""";

    /**
     * @param connection an open database
     * @param table      a table name
     * @return {@code true} if the table exists
     * @throws SQLException if the database can't be asked
     */
    private static boolean hasTable(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            statement.setString(1, table);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    /**
     * @return the connection settings to only read, waiting a moment if the Modrinth App writes
     */
    private static SQLiteConfig readOnly() {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        config.setBusyTimeout(BUSY_TIMEOUT);
        return config;
    }

    /**
     * @param meta the columns of a query
     * @return the column index by lowercase name
     * @throws SQLException if the columns can't be read
     */
    private static Map<String, Integer> columns(ResultSetMetaData meta) throws SQLException {
        Map<String, Integer> columns = new HashMap<>();
        for (int index = 1; index <= meta.getColumnCount(); index++) {
            columns.put(meta.getColumnName(index).toLowerCase(Locale.ROOT), index);
        }
        return columns;
    }

    /**
     * @param rows    the rows, on a row
     * @param columns the column index by name
     * @param name    a column
     * @return its text, {@code null} if the column is missing or blank
     * @throws SQLException if the value can't be read
     */
    private static String text(ResultSet rows, Map<String, Integer> columns, String name) throws SQLException {
        Integer index = columns.get(name);
        if (index == null) return null;
        String value = rows.getString(index);
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * @param rows    the rows, on a row
     * @param columns the column index by name
     * @param name    a column with seconds or milliseconds
     * @return the time in milliseconds, {@code null} if there is none
     * @throws SQLException if the value can't be read
     */
    private static Long time(ResultSet rows, Map<String, Integer> columns, String name) throws SQLException {
        Integer index = columns.get(name);
        if (index == null) return null;
        long value = rows.getLong(index);
        if (rows.wasNull() || value <= 0) return null;
        return value < 100_000_000_000L ? value * 1000 : value;
    }
}
