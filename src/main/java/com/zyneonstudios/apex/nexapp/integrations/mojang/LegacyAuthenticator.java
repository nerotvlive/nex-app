package com.zyneonstudios.apex.nexapp.integrations.mojang;

import com.starxg.keytar.Keytar;
import com.zyneonstudios.apex.nexapp.Main;
import fr.theshark34.openlauncherlib.minecraft.AuthInfos;
import live.nerotv.zyneon.auth.ZyneonAuth;

import java.util.*;

/**
    Microsoft authentication ported from NEX App 3.0, legacy, will be deprecated by full release of NEX App 4.0
 */
public class LegacyAuthenticator {

    private static AuthInfos authInfos = null;
    private static ArrayList<String> authenticatedUUIDs;

    public static void startLogin(boolean save) {
        try {
            setAuthInfos(ZyneonAuth.getAuthInfos(), save);
        } catch (Exception exception) {
            System.err.println("Couldn't fetch the Microsoft token: " + exception.getMessage());
        }

        refreshBrowser();
    }

    public static void refresh(String token, boolean save) {
        try {
            setAuthInfos(ZyneonAuth.getAuthInfos(token), save);
        } catch (Exception exception) {
            System.err.println("Couldn't refresh the Microsoft token: " + exception.getMessage());
        }

        refreshBrowser();
    }

    private static void setAuthInfos(HashMap<ZyneonAuth.AuthInfo, String> authData, boolean save) {
        authInfos = new AuthInfos(authData.get(ZyneonAuth.AuthInfo.USERNAME), authData.get(ZyneonAuth.AuthInfo.ACCESS_TOKEN), authData.get(ZyneonAuth.AuthInfo.UUID));
        Main.getNEXApp().setAuthInfos(authInfos);
        if(save) {
            save(authData);
        }
    }

    private static void save(HashMap<ZyneonAuth.AuthInfo, String> authData) {
        try {
            String UUID = Base64.getEncoder().encodeToString(authData.get(ZyneonAuth.AuthInfo.UUID).getBytes());
            String token = Base64.getEncoder().encodeToString(authData.get(ZyneonAuth.AuthInfo.REFRESH_TOKEN).getBytes());
            Keytar.getInstance().setPassword("ZNA||00||00","0",UUID);
            Keytar.getInstance().setPassword("ZNA||01||00",UUID+"_0",token);
            Main.getNEXApp().getData().ensure("data.authentication.uuids",new ArrayList<String>());
            if(!authenticatedUUIDs.contains(UUID)) {
                authenticatedUUIDs.add(UUID);
            }
            Main.getNEXApp().getData().set("data.authentication.uuids",authenticatedUUIDs);
            Main.getNEXApp().getData().set("data.authentication.names."+UUID,Base64.getEncoder().encodeToString(getUsername().getBytes()));
        } catch (Exception e) {
            System.err.println("Couldn't save credentials:" +e.getMessage());
        }
    }

    public static void logout() {
        logout(authInfos.getUuid());
    }

    public static void logout(String decryptedUUID) {
        try {
            String encryptedUUID = Base64.getEncoder().encodeToString(decryptedUUID.getBytes());
            Keytar.getInstance().deletePassword("ZNA||00||00","0");
            Keytar.getInstance().deletePassword("ZNA||01||00",encryptedUUID+"_0");
            Main.getNEXApp().getData().ensure("data.authentication.uuids",new ArrayList<String>());
            if(authenticatedUUIDs.contains(encryptedUUID)) {
                authenticatedUUIDs.remove(encryptedUUID);
                Main.getNEXApp().getData().set("data.authentication.uuids",authenticatedUUIDs);
            }
            Main.getNEXApp().getData().delete("data.authentication.names."+encryptedUUID);
        } catch (Exception e) {
            System.err.println("Couldn't delete credentials: " + e.getMessage());
        }

        if(Objects.equals(getUUID(), decryptedUUID)) {
            authInfos = null;
            Main.getNEXApp().setAuthInfos(null);
        }

        refreshBrowser();

        if(authInfos == null) {
            if (!authenticatedUUIDs.isEmpty()) {
                try {
                    refresh(new String(Base64.getDecoder().decode(Keytar.getInstance().getPassword("ZNA||01||00", authenticatedUUIDs.getFirst() + "_0"))), true);
                } catch (Exception e) {
                    System.err.println("Couldn't refresh the Microsoft token: " + e.getMessage());
                }
            }
        }
    }

    public static String getUUID() {
        if(authInfos!=null) {
            return authInfos.getUuid();
        }
        return null;
    }

    public static String getUsername() {
        if(authInfos!=null) {
            return authInfos.getUsername();
        }
        return null;
    }

    public static boolean isLoggedIn() {
        return authInfos != null;
    }

    public static void init() {
        Main.getNEXApp().getData().ensure("data.authentication.uuids",new ArrayList<String>());
        authenticatedUUIDs = new ArrayList<>();
        if (Main.getNEXApp().getData().get("data.authentication.uuids") instanceof List<?> stored) {
            for (Object uuid : stored) {
                if (uuid != null) authenticatedUUIDs.add(uuid.toString());
            }
        }
    }

    public static List<String> getAuthenticatedUUIDs() {
        return List.copyOf(authenticatedUUIDs);
    }

    public static String getAuthenticatedUsername(String UUID) {
        if(authenticatedUUIDs.contains(UUID)) {
            return Main.getNEXApp().getData().getString("data.authentication.names."+UUID);
        }
        return null;
    }

    public static List<String> getDecryptedAuthenticatedUUIDs() {
        ArrayList<String> decryptedUUIDs = new ArrayList<>();
        for(String s:authenticatedUUIDs) {
            decryptedUUIDs.add(new String(Base64.getDecoder().decode(s)));
        }
        return decryptedUUIDs;
    }

    public static String getDecryptedAuthenticatedUsername(String UUID) {
        String name = null;
        if(authenticatedUUIDs.contains(UUID)) {
            name = Main.getNEXApp().getData().getString("data.authentication.names."+UUID);
        } else if(authenticatedUUIDs.contains(Base64.getEncoder().encodeToString(UUID.getBytes()))) {
            UUID = Base64.getEncoder().encodeToString(UUID.getBytes());
            name = Main.getNEXApp().getData().getString("data.authentication.names."+UUID);
        }
        return new String(Base64.getDecoder().decode(name));
    }

    private static void refreshBrowser() {
        if(Main.getNEXApp().getWindow() != null) {
            if(Main.getNEXApp().getWindow().getUrl().contains("page=settings")) {
                Main.getNEXApp().getWindow().loadUrl(Main.getBaseUrl()+"?page=settings.html&st=account-settings&app=true");
            } else if(Main.getNEXApp().getWindow().getUrl().contains("page=library")|| Main.getNEXApp().getWindow().getUrl().contains("page=login")) {
                Main.getNEXApp().getWindow().reload();
            }
        }
    }
}