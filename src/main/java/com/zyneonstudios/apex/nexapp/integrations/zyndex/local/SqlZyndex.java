package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.PersistentZyndex;

import java.sql.Connection;

/** An index intended for SQL persistence, which is not yet implemented. */
public class SqlZyndex extends LocalZyndex implements PersistentZyndex {

    /** Connection intended for persistence operations. */
    private Connection sqlConnection;
    /** Prefix for the intended SQL tables. */
    private final String prefix;

    /**
     * Creates an index with the default table prefix.
     * @param sqlConnection the database connection
     */
    public SqlZyndex(Connection sqlConnection) {
        this.sqlConnection = sqlConnection;
        this.prefix = "zdx_";
    }

    /** Creates an index with a custom table prefix.
     * @param sqlConnection the database connection
     * @param prefix the table prefix
     */
    public SqlZyndex(Connection sqlConnection, String prefix) {
        this.sqlConnection = sqlConnection;
        this.prefix = prefix;
    }

    /** @return the database connection */
    public Connection getSqlConnection() {
        return sqlConnection;
    }

    /** @param sqlConnection the replacement connection */
    public void setSqlConnection(Connection sqlConnection) {
        this.sqlConnection = sqlConnection;
    }

    /** @return the table prefix */
    public String getPrefix() {
        return prefix;
    }

    /** {@inheritDoc} */
@Override @Deprecated
    public boolean load() {
        return reload();
    }

    /** {@inheritDoc} */
@Override
    public boolean reload() {
        return false;
    }

    /** {@inheritDoc} */
@Override
    public boolean save() {
        return false;
    }
}
