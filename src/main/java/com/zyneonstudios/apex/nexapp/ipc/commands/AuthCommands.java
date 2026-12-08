package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * The account commands: {@code auth.status} (all accounts, the active one and the login state),
 * {@code auth.active}, {@code auth.loginState}, {@code auth.login}, {@code auth.logout}, {@code auth.logoutAll} and
 * {@code auth.switch}.
 */
public final class AuthCommands {

    /** Not instantiable. */
    private AuthCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("auth.status", _ -> status());
        router.register("auth.active", _ -> active());
        router.register("auth.loginState", _ -> loginState());
        router.register("auth.login", _ -> login());
        router.register("auth.logout", AuthCommands::logout);
        router.register("auth.logoutAll", _ -> logoutAll());
        router.register("auth.switch", AuthCommands::switchAccount);
    }

    /**
     * @return the account manager, {@code null} while the accounts aren't loaded
     */
    private static AccountManager accounts() {
        return Main.getNEXApp().getAccountManager();
    }

    /**
     * @return the account manager
     * @throws IpcException with status {@code 503} while the accounts aren't loaded
     */
    private static AccountManager requireAccounts() {
        AccountManager manager = accounts();
        if (manager == null) {
            throw IpcException.unavailable("The accounts are not loaded yet");
        }
        return manager;
    }

    /**
     * @return all accounts with lookup tables by id and name, the active account and the login state
     */
    public static ObjectNode status() {
        AccountManager manager = accounts();
        List<AccountManager.AccountInfo> list = manager == null ? List.of() : manager.getAccounts();
        ObjectNode root = Json.object();
        root.put("authenticated", manager != null && manager.isLoggedIn());
        root.set("active", active());
        ArrayNode uuids = root.putArray("uuids");
        ArrayNode names = root.putArray("names");
        ObjectNode byUuid = root.putObject("byuuid");
        ObjectNode byName = root.putObject("byname");
        ArrayNode accountArray = root.putArray("accounts");
        for (AccountManager.AccountInfo account : list) {
            uuids.add(account.uuid());
            names.add(account.username());
            byUuid.put(account.uuid(), account.username());
            byName.put(account.username(), account.uuid());
            accountArray.add(Json.mapper().valueToTree(account));
        }
        root.set("login", loginState());
        return root;
    }

    /**
     * @return id and name of the active account, both {@code null} without one
     */
    private static ObjectNode active() {
        AccountManager manager = accounts();
        AccountManager.AccountInfo active = manager == null ? null : manager.getActive();
        ObjectNode root = Json.object();
        if (active == null) {
            root.putNull("uuid");
            root.putNull("username");
        } else {
            root.put("uuid", active.uuid());
            root.put("username", active.username());
            root.put("loginRequired", active.loginRequired());
        }
        return root;
    }

    /**
     * @return the state and message of the running or last login
     */
    private static ObjectNode loginState() {
        AccountManager manager = accounts();
        ObjectNode login = Json.object();
        login.put("state", manager == null ? AccountManager.LoginState.IDLE.name() : manager.getLoginState().name());
        login.put("message", manager == null ? null : manager.getLoginMessage());
        return login;
    }

    /**
     * Starts the Microsoft login, which opens the browser.
     *
     * @return the login state
     */
    private static ObjectNode login() {
        requireAccounts().login();
        return loginState();
    }

    /**
     * Signs an account out.
     *
     * @param request the payload may contain {@code uuid}, otherwise the active account is signed out
     * @return the new status
     */
    private static ObjectNode logout(IpcRequest request) {
        AccountManager manager = requireAccounts();
        String target = request.string("uuid");
        if (target == null && manager.getActive() != null) {
            target = manager.getActive().uuid();
        }
        if (target == null || !manager.logout(target)) {
            throw IpcException.notFound("Unknown account");
        }
        return status();
    }

    /**
     * Signs every account out and deletes all stored credentials.
     *
     * @return the new status
     */
    private static ObjectNode logoutAll() {
        requireAccounts().logoutAll();
        return status();
    }

    /**
     * Makes another account the active one.
     *
     * @param request the payload contains {@code uuid}
     * @return the new status
     */
    private static ObjectNode switchAccount(IpcRequest request) {
        AccountManager manager = requireAccounts();
        String uuid = request.string("uuid");
        if (uuid == null || !manager.switchAccount(uuid)) {
            throw IpcException.notFound("Unknown account");
        }
        manager.prepareActiveAccount();
        return status();
    }
}
