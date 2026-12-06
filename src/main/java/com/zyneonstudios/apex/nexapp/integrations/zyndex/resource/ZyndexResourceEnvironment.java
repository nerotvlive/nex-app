package com.zyneonstudios.apex.nexapp.integrations.zyndex.resource;

/** Client and server compatibility of a resource. */
public enum ZyndexResourceEnvironment {

    /** Required on both client and server. */
    CLIENT_AND_SERVER,
    /** Required on the client and optional on the server. */
    CLIENT_AND_SERVER_OPTIONAL,
    /** Optional on the client and required on the server. */
    CLIENT_OPTIONAL_AND_SERVER,
    /** Used only by the client. */
    CLIENT_ONLY,
    /** Used only by the server. */
    SERVER_ONLY,
    /** The environment is unspecified. */
    UNKNOWN
}
