package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** Client and server compatibility of a resource. */
public enum ZyndexResourceEnvironment {

    CLIENT_AND_SERVER,
    CLIENT_AND_SERVER_OPTIONAL,
    CLIENT_OPTIONAL_AND_SERVER,
    CLIENT_ONLY,
    SERVER_ONLY,
    UNKNOWN
}
