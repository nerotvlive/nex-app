package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.PersistentZyndex;

/** An index intended for JSON file persistence, which is not yet implemented. */
public class JsonFileZyndex extends LocalZyndex implements PersistentZyndex {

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