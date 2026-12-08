package com.zyneonstudios.apex.nexapp.integrations.zyndex;

/** An editable index with a persistence lifecycle. */
public interface PersistentZyndex extends EditableZyndex {

    /** {@return whether loading succeeded} */
    boolean load();
    /** {@return whether reloading from storage succeeded} */
    boolean reload();
    /** {@return whether saving to storage succeeded} */
    boolean save();
}