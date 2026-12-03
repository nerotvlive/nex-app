package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.zyneonstudios.apex.nexapp.server.controller.AuthenticationController.CSRF_HEADER;

/**
 * REST access to the skin library and the player skin, the same operations the {@link SkinEditorBridge} offers the
 * webview. A browser on this computer uses it when it shows the frontend without the webview bindings, for example
 * the development server.
 * <p>
 * Every endpoint is a {@code POST} request with a JSON body and the header {@value AuthenticationController#CSRF_HEADER},
 * so other websites can neither read the library nor change it. The answers are the maps of the
 * {@link SkinEditorBridge}: {@code status} is {@code ok} or {@code error} with a {@code message}.
 */
@RestController
@RequestMapping("/api/skins")
public class SkinController {

    private static ResponseEntity<Map<String, Object>> answer(String csrf, Map<String, Object> body, Function<Map<String, Object>, Map<String, Object>> action) {
        if (csrf == null) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("status", "error");
            error.put("message", "Missing " + CSRF_HEADER + " header");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
        }
        return ResponseEntity.ok(action.apply(body == null ? Map.of() : body));
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : value.toString();
    }

    /**
     * Lists the library.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @return the characters and loose skins, see {@link SkinEditorBridge#listLibrary()}
     */
    @PostMapping("/library/list")
    public ResponseEntity<Map<String, Object>> list(@RequestHeader(value = CSRF_HEADER, required = false) String csrf) {
        return answer(csrf, null, _ -> SkinEditorBridge.listLibrary());
    }

    /**
     * Writes an outfit, body: {@code character}, {@code outfit}, {@code data} and {@code overwrite}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#writeOutfit(String, String, String, boolean)}
     */
    @PostMapping("/library/write")
    public ResponseEntity<Map<String, Object>> write(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.writeOutfit(text(b, "character"), text(b, "outfit"), text(b, "data"), Boolean.TRUE.equals(b.get("overwrite"))));
    }

    /**
     * Creates a character folder, body: {@code name}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#createCharacter(String)}
     */
    @PostMapping("/library/character")
    public ResponseEntity<Map<String, Object>> createCharacter(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.createCharacter(text(b, "name")));
    }

    /**
     * Renames a library entry, body: {@code path} and {@code name}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#renameEntry(String, String)}
     */
    @PostMapping("/library/rename")
    public ResponseEntity<Map<String, Object>> rename(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.renameEntry(text(b, "path"), text(b, "name")));
    }

    /**
     * Deletes a library entry, body: {@code path}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#deleteEntry(String)}
     */
    @PostMapping("/library/delete")
    public ResponseEntity<Map<String, Object>> delete(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.deleteEntry(text(b, "path")));
    }

    /**
     * Stores the display name of a character, body: {@code folder} and {@code name}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#writeDisplayName(String, String)}
     */
    @PostMapping("/library/name")
    public ResponseEntity<Map<String, Object>> name(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.writeDisplayName(text(b, "folder"), text(b, "name")));
    }

    /**
     * Overwrites a skin of the library, body: {@code path} and {@code data}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#saveLibraryFile(String, String)}
     */
    @PostMapping("/library/save")
    public ResponseEntity<Map<String, Object>> save(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.saveLibraryFile(text(b, "path"), text(b, "data")));
    }

    /**
     * Opens a library folder in the file manager, body: {@code path}, without it the library itself.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#openFolder(String)}
     */
    @PostMapping("/library/folder")
    public ResponseEntity<Map<String, Object>> folder(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.openFolder(text(b, "path")));
    }

    /**
     * Opens library skins in the skin editor window of the app, body: {@code paths}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#openInEditor(List)}
     */
    @PostMapping("/editor")
    public ResponseEntity<Map<String, Object>> editor(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.openInEditor(b.get("paths") instanceof List<?> paths ? paths.stream().map(String::valueOf).toList() : List.of()));
    }

    /**
     * Loads the current skin of a player, body: {@code uuid}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#fetchPlayerSkin(String)}
     */
    @PostMapping("/player")
    public ResponseEntity<Map<String, Object>> player(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.fetchPlayerSkin(text(b, "uuid")));
    }

    /**
     * Loads the capes of a player, body: {@code uuid}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#playerCapes(String)}
     */
    @PostMapping("/capes")
    public ResponseEntity<Map<String, Object>> capes(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.playerCapes(text(b, "uuid")));
    }

    /**
     * Uploads a skin to the active account, body: {@code data}, {@code variant}, {@code capeMode} and {@code capeId}.
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return see {@link SkinEditorBridge#applyPlayerSkin(String, String, String, String)}
     */
    @PostMapping("/apply")
    public ResponseEntity<Map<String, Object>> apply(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        return answer(csrf, body, b -> SkinEditorBridge.applyPlayerSkin(text(b, "data"), text(b, "variant"), text(b, "capeMode"), text(b, "capeId")));
    }
}
