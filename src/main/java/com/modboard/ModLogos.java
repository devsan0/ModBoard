package com.modboard;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.neoforge.resource.ResourcePackLoader;
import net.neoforged.neoforgespi.language.IModInfo;

/**
 * Lazily loads mod logos as dynamic textures and caches them for the lifetime of the game.
 * A mod logo is searched in the mod jar root (the {@code logoFile} from {@code mods.toml} and
 * the usual {@code icon.png} / {@code logo.png} names) and then in the mod's {@code assets}.
 */
public final class ModLogos {
    private static final Map<String, Optional<Logo>> CACHE = new HashMap<>();

    private ModLogos() {}

    public record Logo(ResourceLocation texture, int width, int height) {}

    @Nullable
    public static Logo get(ModEntry entry) {
        return CACHE.computeIfAbsent(entry.id(), ignored -> Optional.ofNullable(load(entry))).orElse(null);
    }

    public static void clear() {
        CACHE.clear();
    }

    @Nullable
    private static Logo load(ModEntry entry) {
        IModInfo info = entry.info();
        String modId = entry.id();
        Set<String> rootCandidates = new LinkedHashSet<>();
        info.getLogoFile().ifPresent(path -> {
            String normalized = normalizeRootPath(path);
            if (!normalized.isEmpty()) {
                rootCandidates.add(normalized);
            }
        });
        rootCandidates.add("icon.png");
        rootCandidates.add("logo.png");

        Logo fromPack = loadFromModPack(modId, info, rootCandidates);
        if (fromPack != null) {
            return fromPack;
        }
        return loadFromAssets(modId, info);
    }

    @Nullable
    private static Logo loadFromModPack(String modId, IModInfo info, Set<String> candidates) {
        Optional<Pack.ResourcesSupplier> supplierOpt;
        try {
            supplierOpt = ResourcePackLoader.getPackFor(modId);
        } catch (RuntimeException ex) {
            return null;
        }
        if (supplierOpt.isEmpty()) {
            return null;
        }
        PackLocationInfo location = new PackLocationInfo("mod/" + modId, net.minecraft.network.chat.Component.empty(), PackSource.BUILT_IN, Optional.empty());
        try (PackResources pack = supplierOpt.get().openPrimary(location)) {
            for (String candidate : candidates) {
                IoSupplier<InputStream> resource = pack.getRootResource(candidate.split("[/\\\\]"));
                if (resource == null) {
                    continue;
                }
                try (InputStream in = resource.get()) {
                    Logo logo = register(NativeImage.read(in), info.getLogoBlur());
                    if (logo != null) {
                        return logo;
                    }
                } catch (IOException | RuntimeException ex) {
                    ModBoardMod.LOGGER.debug("Could not read logo '{}' of mod {}", candidate, modId, ex);
                }
            }
        } catch (RuntimeException ex) {
            ModBoardMod.LOGGER.debug("Could not open resource pack of mod {} while loading its logo", modId, ex);
        }
        return null;
    }

    @Nullable
    private static Logo loadFromAssets(String modId, IModInfo info) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return null;
        }
        Set<String> assetCandidates = new LinkedHashSet<>();
        info.getLogoFile().ifPresent(path -> {
            String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
            while (normalized.startsWith("/")) {
                normalized = normalized.substring(1);
            }
            String prefix = "assets/" + modId.toLowerCase(Locale.ROOT) + "/";
            if (normalized.startsWith(prefix)) {
                normalized = normalized.substring(prefix.length());
            }
            if (!normalized.isEmpty()) {
                assetCandidates.add(normalized);
            }
        });
        assetCandidates.add("icon.png");
        assetCandidates.add("logo.png");
        assetCandidates.add("textures/icon.png");
        assetCandidates.add("textures/logo.png");
        assetCandidates.add("textures/gui/logo.png");

        for (String candidate : assetCandidates) {
            ResourceLocation location = ResourceLocation.tryParse(modId + ":" + candidate);
            if (location == null) {
                continue;
            }
            try {
                Optional<Resource> resource = minecraft.getResourceManager().getResource(location);
                if (resource.isEmpty()) {
                    continue;
                }
                try (InputStream in = resource.get().open()) {
                    Logo logo = register(NativeImage.read(in), info.getLogoBlur());
                    if (logo != null) {
                        return logo;
                    }
                }
            } catch (IOException | RuntimeException ex) {
                ModBoardMod.LOGGER.debug("Could not read asset logo '{}' of mod {}", candidate, modId, ex);
            }
        }
        return null;
    }

    private static String normalizeRootPath(String path) {
        String normalized = path.replace('\\', '/').trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    @Nullable
    private static Logo register(@Nullable NativeImage image, boolean blur) {
        if (image == null) {
            return null;
        }
        try {
            int width = image.getWidth();
            int height = image.getHeight();
            DynamicTexture texture = new DynamicTexture(image) {
                @Override
                public void upload() {
                    this.bind();
                    NativeImage pixels = this.getPixels();
                    if (pixels != null) {
                        pixels.upload(0, 0, 0, 0, 0, pixels.getWidth(), pixels.getHeight(), blur, false, false, false);
                    }
                }
            };
            ResourceLocation location = Minecraft.getInstance().getTextureManager().register("modboard_mod_logo", texture);
            return new Logo(location, width, height);
        } catch (RuntimeException ex) {
            image.close();
            ModBoardMod.LOGGER.debug("Could not register a mod logo texture", ex);
            return null;
        }
    }
}
