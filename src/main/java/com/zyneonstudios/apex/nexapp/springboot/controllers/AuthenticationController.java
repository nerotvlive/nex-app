package com.zyneonstudios.apex.nexapp.springboot.controllers;

import com.zyneonstudios.apex.nexapp.integrations.mojang.LegacyAuthenticator;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashMap;

@RestController
@RequestMapping({"/api/auth","/api/authentication"})
public class AuthenticationController {

    private HashMap<String, String> getAccounts() {
        HashMap<String, String> accounts = new HashMap<>();

        if(LegacyAuthenticator.isLoggedIn()) {
            accounts.put(LegacyAuthenticator.getUUID(), LegacyAuthenticator.getUsername());
        }

        for (String u : LegacyAuthenticator.getDecryptedAuthenticatedUUIDs()) {
            if (!LegacyAuthenticator.isLoggedIn()||!u.equals(LegacyAuthenticator.getUUID())) {
                try {
                    String n = LegacyAuthenticator.getDecryptedAuthenticatedUsername(u);
                    accounts.put(u, n);
                } catch (Exception e) {
                    System.err.println("An error occurred while retrieving account information for "+u+": " + e.getMessage());
                }
            }
        }

        return accounts;
    }

    @GetMapping({"","/"})
    public ObjectNode getRoot(HttpServletRequest request) {
        ObjectNode root = ApiController.getObjectMapper().createObjectNode();
        HashMap<String, String> accounts = getAccounts();
        root.put("authenticated", LegacyAuthenticator.isLoggedIn());
        root.putPOJO("active", getActive(request));
        root.putPOJO("uuids", getUuidList(accounts));
        root.putPOJO("names", getNameList(accounts));
        root.putPOJO("byuuid", getByUuidList(accounts));
        root.putPOJO("byname", getByNameList(accounts));
        return root;
    }

    @GetMapping({"/active","/active/"})
    public ObjectNode getActive(HttpServletRequest request) {
        ObjectNode root = ApiController.getObjectMapper().createObjectNode();
        if(LegacyAuthenticator.isLoggedIn()) {
            root.put("uuid", LegacyAuthenticator.getUUID());
            root.put("username", LegacyAuthenticator.getUsername());
        } else {
            root.putNull("uuid");
            root.putNull("username");
        }
        return root;
    }

    public ArrayNode getUuidList(HashMap<String, String> accounts) {
        ArrayNode root = ApiController.getObjectMapper().createArrayNode();
        for (String u : accounts.keySet()) {
            root.add(u);
        }
        return root;
    }

    public ArrayNode getNameList(HashMap<String, String> accounts) {
        ArrayNode root = ApiController.getObjectMapper().createArrayNode();
        for (String n : accounts.values()) {
            root.add(n);
        }
        return root;
    }

    public ObjectNode getByUuidList(HashMap<String, String> accounts) {
        ObjectNode root = ApiController.getObjectMapper().createObjectNode();
        for (String u : accounts.keySet()) {
            root.put(u, accounts.get(u));
        }
        return root;
    }

    public ObjectNode getByNameList(HashMap<String, String> accounts) {
        ObjectNode root = ApiController.getObjectMapper().createObjectNode();
        for (String u : accounts.keySet()) {
            root.put(accounts.get(u),u);
        }
        return root;
    }

    @GetMapping({"/uuid","/uuid/","/uuids","/uuids/"})
    public ArrayNode getUuidList(HttpServletRequest request) {
        return getUuidList(getAccounts());
    }

    @GetMapping({"/name","/name/","/names","/names/","/username","/username/","/usernames","/usernames/"})
    public ArrayNode getNameList(HttpServletRequest request) {
        return getNameList(getAccounts());
    }

    @GetMapping({"/byuuid","/byuuid/","/byuuids","/byuuids/"})
    public ObjectNode getByUuidList(HttpServletRequest request) {
        return getByUuidList(getAccounts());
    }

    @GetMapping({"/byname","/byname/","/bynames","/bynames/","/byusername","/byusername/","/byusernames","/byusernames/"})
    public ObjectNode getByNameList(HttpServletRequest request) {
        return getByNameList(getAccounts());
    }
}
