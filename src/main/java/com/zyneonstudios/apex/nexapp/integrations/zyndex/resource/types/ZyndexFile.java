package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceVersion;

/** Metadata common to downloadable file versions. */
public interface ZyndexFile extends ZyndexResourceVersion {

    /** {@return {@link ZyndexResourceType#FILE}} */
    @Override
    default ZyndexResourceType type() {
        return ZyndexResourceType.FILE;
    }

    /** {@return the file name of this resource} */
    String fileName();

    /** {@return the path of this resource} */
    String filePath();

    /** {@return the hexadecimal hash of this resource, or null if unspecified} */
    String fileHash();

    /** {@return the algorithm used for the file hash, such as SHA-256 or SHA-1, or null if unspecified} */
    String fileHashAlgorithm();

    /** {@return the file size in bytes, or -1 if unknown} */
    long fileSize();
}
