package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Player skins for the frontend, loaded by the app itself so the frontend doesn't depend on other websites.
 */
@RestController
@RequestMapping("/api/skins")
public class SkinController {

    /**
     * The skin texture of a player, for faces and heads. Not cached by the browser, the app caches it itself and
     * replaces it when a skin is applied through the app.
     *
     * @param uuid     the profile id, preferred if given
     * @param username the player name, used if no profile id is given
     * @return the skin as PNG, 404 if the player or the skin can't be found
     */
    @GetMapping("/texture")
    public ResponseEntity<byte[]> texture(@RequestParam(required = false) String uuid, @RequestParam(required = false) String username) {
        byte[] png = SkinEditorBridge.playerTexture(uuid, username);
        if (png == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(png);
    }
}
