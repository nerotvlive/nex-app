package com.zyneonstudios.apex.nexapp.connect;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON mapper for the Apex protocol. It ignores unknown fields and reads unknown enum values as {@code null}, so
 * newer servers with additional fields or values don't break the client.
 */
final class ApexJson {

    /** The shared, thread-safe mapper. */
    static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
            .build();

    /** Not instantiable. */
    private ApexJson() {
    }
}
