package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks the files of new instances. */
class StoredInstanceTest {

    /** The owner is also the publisher of the version, without one it is anonymous. */
    @Test
    void storesOwner() {
        ObjectNode owned = StoredInstance.create("a", "A", "1.0", "1.21.4", ModLoader.VANILLA, null, " Steve ", 1);
        assertEquals("Steve", owned.path("owner").asString());
        assertEquals("Steve", owned.path("latestVersion").path("publisher").asString());
        ObjectNode anonymous = StoredInstance.create("b", "B", "1.0", "1.21.4", ModLoader.VANILLA, null, "", 1);
        assertEquals(StoredInstance.ANONYMOUS_OWNER, anonymous.path("owner").asString());
        assertEquals("Anonymous", StoredInstance.create("c", "C", "1.0", "1.21.4", ModLoader.VANILLA, null, 1)
                .path("latestVersion").path("publisher").asString());
    }
}
