package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceVersion;

/**
 * Represents a file type Zyndex resource with no further definition.
 */
public interface ZyndexFile extends ZyndexResourceVersion {

    /**
     * Returns the type of the resource
     * @return defaults to FILE
     */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.FILE;
    }

    /**
     * @return the file name of this resource
     */
    String fileName();

    /**
     * @return the path of this resource
     */
    String filePath();

    /**
     * @return the hash of this resource
     */
    String fileHash();
}