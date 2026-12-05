package com.zyneonstudios.apex.nexapp.connect;

/**
 * The state of the Apex Connect connection as the frontend shows it.
 */
public enum ApexConnectStatus {

    /** No Apex server is configured, Apex Connect is off. */
    DISABLED,
    /** No Minecraft account is signed in to NEX App. */
    NO_ACCOUNT,
    /** Signing in or connecting. */
    CONNECTING,
    /** Connected, the server sent {@code hello}. */
    CONNECTED,
    /** Not connected, the next attempt is scheduled. */
    OFFLINE,
    /** The account is not on the allowlist of the server. No further attempts. */
    NOT_ON_ALLOWLIST,
    /** The account is banned. Temporary bans are retried after their end. */
    BANNED,
    /** The session was ended (signed out elsewhere, account deleted). No further attempts until restart or switch. */
    SIGNED_OUT,
    /** The Minecraft account has to sign in again in NEX App first. */
    MINECRAFT_LOGIN_REQUIRED
}
