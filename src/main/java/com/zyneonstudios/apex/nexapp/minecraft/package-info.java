/**
 * Installs and launches Minecraft: every vanilla version from Mojang's manifest and the mod loaders Fabric, Quilt,
 * Forge and NeoForge.
 * <p>
 * {@link com.zyneonstudios.apex.nexapp.minecraft.MinecraftLauncher} is the entry point. It keeps versions, libraries,
 * assets and Java runtimes in one shared directory (see {@link com.zyneonstudios.apex.nexapp.minecraft.MinecraftPaths}),
 * while every game gets its own game directory through
 * {@link com.zyneonstudios.apex.nexapp.minecraft.LaunchOptions}. Java runtimes are Azul Zulu builds.
 */
package com.zyneonstudios.apex.nexapp.minecraft;
