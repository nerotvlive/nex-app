package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * REST access to the {@link AccountManager}: the signed in accounts, the active account and signing in, out and
 * switching.
 * <p>
 * Requests that change something have to be {@code POST} requests with the header {@value #CSRF_HEADER}. Browsers
 * only send that header after a CORS preflight, which this server only allows for the official web version (see
 * {@link com.zyneonstudios.apex.nexapp.server.config.WebOriginFilter}), so other websites can't sign the user out or
 * open the sign in window.
 */
@RestController
@RequestMapping({"/api/auth", "/api/authentication"})
public class AuthenticationController {

    /** Header every changing request has to send. */
    public static final String CSRF_HEADER = "X-NEX-App";

    private static AccountManager accounts() {
        return Main.getNEXApp().getAccountManager();
    }

    /**
     * Describes all accounts. The fields {@code uuids}, {@code names}, {@code byuuid} and {@code byname} are kept for
     * older frontend code, {@code accounts} holds the full information.
     *
     * @return the authentication status
     */
    @GetMapping({"", "/"})
    public ObjectNode getRoot() {
        AccountManager manager = accounts();
        List<AccountManager.AccountInfo> list = manager == null ? List.of() : manager.getAccounts();
        ObjectNode root = Json.object();
        root.put("authenticated", manager != null && manager.isLoggedIn());
        root.set("active", getActive());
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
        root.set("login", getLogin());
        return root;
    }

    /**
     * @return the profile id and name of the active account, both {@code null} if no account is active
     */
    @GetMapping({"/active", "/active/"})
    public ObjectNode getActive() {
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
     * @return the profile ids of all accounts
     */
    @GetMapping({"/uuid", "/uuid/", "/uuids", "/uuids/"})
    public ArrayNode getUuidList() {
        return (ArrayNode) getRoot().get("uuids");
    }

    /**
     * @return the names of all accounts
     */
    @GetMapping({"/name", "/name/", "/names", "/names/", "/username", "/username/", "/usernames", "/usernames/"})
    public ArrayNode getNameList() {
        return (ArrayNode) getRoot().get("names");
    }

    /**
     * @return the names of all accounts by profile id
     */
    @GetMapping({"/byuuid", "/byuuid/", "/byuuids", "/byuuids/"})
    public ObjectNode getByUuidList() {
        return (ObjectNode) getRoot().get("byuuid");
    }

    /**
     * @return the profile ids of all accounts by name
     */
    @GetMapping({"/byname", "/byname/", "/bynames", "/bynames/", "/byusername", "/byusername/", "/byusernames", "/byusernames/"})
    public ObjectNode getByNameList() {
        return (ObjectNode) getRoot().get("byname");
    }

    /**
     * @return the state of the last sign in: {@code state} is IDLE, RUNNING, SUCCESS or ERROR, {@code message}
     * holds the signed in name or the error
     */
    @GetMapping({"/login", "/login/"})
    public ObjectNode getLogin() {
        AccountManager manager = accounts();
        ObjectNode login = Json.object();
        login.put("state", manager == null ? AccountManager.LoginState.IDLE.name() : manager.getLoginState().name());
        login.put("message", manager == null ? null : manager.getLoginMessage());
        return login;
    }

    /**
     * Opens the Microsoft sign in window. Returns immediately, poll {@code GET /api/auth/login} for the result.
     *
     * @param csrf the {@value #CSRF_HEADER} header
     * @return the sign in state
     */
    @PostMapping({"/login", "/login/"})
    public ResponseEntity<ObjectNode> login(@RequestHeader(value = CSRF_HEADER, required = false) String csrf) {
        if (csrf == null) return forbidden();
        AccountManager manager = accounts();
        if (manager == null) return unavailable();
        manager.login();
        return ResponseEntity.ok(getLogin());
    }

    /**
     * Signs an account out.
     *
     * @param csrf the {@value #CSRF_HEADER} header
     * @param uuid the profile id, the active account if omitted
     * @return the new authentication status
     */
    @PostMapping({"/logout", "/logout/"})
    public ResponseEntity<ObjectNode> logout(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestParam(required = false) String uuid) {
        if (csrf == null) return forbidden();
        AccountManager manager = accounts();
        if (manager == null) return unavailable();
        String target = uuid != null ? uuid : manager.getActive() != null ? manager.getActive().uuid() : null;
        if (target == null || !manager.logout(target)) return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiController.error("404", "Unknown account"));
        return ResponseEntity.ok(getRoot());
    }

    /**
     * Makes another account the active one.
     *
     * @param csrf the {@value #CSRF_HEADER} header
     * @param uuid the profile id
     * @return the new authentication status
     */
    @PostMapping({"/switch", "/switch/"})
    public ResponseEntity<ObjectNode> switchAccount(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestParam String uuid) {
        if (csrf == null) return forbidden();
        AccountManager manager = accounts();
        if (manager == null) return unavailable();
        if (!manager.switchAccount(uuid)) return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiController.error("404", "Unknown account"));
        manager.prepareActiveAccount();
        return ResponseEntity.ok(getRoot());
    }

    private static ResponseEntity<ObjectNode> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiController.error("403", "Missing " + CSRF_HEADER + " header"));
    }

    private static ResponseEntity<ObjectNode> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiController.error("503", "The accounts are not loaded yet"));
    }
}
