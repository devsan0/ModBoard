package com.modboard;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
 *
 * <p>Reading and decoding PNG files used to happen on the render thread the first time a card
 * scrolled into view, which caused visible stutters on large mod packs. Now decoding happens
 * on a background thread (at most a handful of images in flight) and the finished images are
 * uploaded to the GPU on the render thread with a small per-frame budget.</p>
 */
public final class ModLogos {
    /** Maximum dimension kept for a logo texture; cards never display them bigger than that. */
    private static final int MAX_LOGO_SIZE = 128;
    /** How many background decodes may be queued at the same time. */
    private static final int MAX_IN_FLIGHT = 16;
    /** How many decoded textures are uploaded to the GPU per frame. */
    private static final int MAX_UPLOADS_PER_FRAME = 2;

    private static final Map<String, Optional<Logo>> CACHE = new HashMap<>();
    private static final Map<String, Optional<Decoded>> READY = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Queue<String> COMPLETED = new ConcurrentLinkedQueue<>();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ModBoard-LogoLoader");
        thread.setDaemon(true);
        return thread;
    });

    private static int uploadsThisFrame;

    private ModLogos() {}

    public record Logo(ResourceLocation texture, int width, int height) {}

    private record Decoded(NativeImage image, boolean blur) {}

    /**
     * Called once at the start of every screen frame on the render thread. Uploads a few
     * finished logos and frees their CPU-side pixel buffers.
     */
    public static void beginFrame() {
        uploadsThisFrame = 0;
        while (uploadsThisFrame < MAX_UPLOADS_PER_FRAME) {
            String id = COMPLETED.poll();
            if (id == null) {
                break;
            }
            Optional<Decoded> decoded = READY.remove(id);
            if (decoded == null) {
                continue;
            }
            Decoded value = decoded.orElse(null);
            if (value == null) {
                CACHE.put(id, Optional.empty());
            } else {
                Logo logo = register(value.image(), value.blur());
                CACHE.put(id, Optional.ofNullable(logo));
            }
            uploadsThisFrame++;
        }
    }

    @Nullable
    public static Logo get(ModEntry entry) {
        String id = entry.id();
        Optional<Logo> cached = CACHE.get(id);
        if (cached != null) {
            return cached.orElse(null);
        }
        if (!IN_FLIGHT.contains(id) && !READY.containsKey(id) && IN_FLIGHT.size() + READY.size() < MAX_IN_FLIGHT) {
            IN_FLIGHT.add(id);
            EXECUTOR.execute(() -> {
                Optional<Decoded> result;
                try {
                    result = Optional.ofNullable(loadDecoded(entry));
                } catch (Throwable throwable) {
                    ModBoardMod.LOGGER.debug("Could not load the logo of mod {}", id, throwable);
                    result = Optional.empty();
                }
                READY.put(id, result);
                COMPLETED.add(id);
                IN_FLIGHT.remove(id);
            });
        }
        // Not ready yet: the card shows its initials placeholder until a later frame.
        return null;
    }

    public static void clear() {
        CACHE.clear();
        READY.clear();
        COMPLETED.clear();
        IN_FLIGHT.clear();
    }

    @Nullable
    private static Decoded loadDecoded(ModEntry entry) {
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

        Decoded fromPack = loadFromModPack(modId, info, rootCandidates);
        if (fromPack != null) {
            return fromPack;
        }
        return loadFromAssets(modId, info);
    }

    @Nullable
    private static Decoded loadFromModPack(String modId, IModInfo info, Set<String> candidates) {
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
                    NativeImage image = NativeImage.read(in);
                    if (image != null) {
                        return new Decoded(prepareImage(image), info.getLogoBlur());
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
    private static Decoded loadFromAssets(String modId, IModInfo info) {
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
                    NativeImage image = NativeImage.read(in);
                    if (image != null) {
                        return new Decoded(prepareImage(image), info.getLogoBlur());
                    }
                }
            } catch (IOException | RuntimeException ex) {
                ModBoardMod.LOGGER.debug("Could not read asset logo '{}' of mod {}", candidate, modId, ex);
            }
        }
        return null;
    }

    /** Shrinks huge logos (some mods ship 512x512+ icons) before they become GPU textures. */
    private static NativeImage prepareImage(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= MAX_LOGO_SIZE && height <= MAX_LOGO_SIZE) {
            return image;
        }
        float scale = Math.min((float) MAX_LOGO_SIZE / width, (float) MAX_LOGO_SIZE / height);
        int newWidth = Math.max(1, Math.round(width * scale));
        int newHeight = Math.max(1, Math.round(height * scale));
        NativeImage resized = null;
        try {
            resized = new NativeImage(NativeImage.Format.RGBA, newWidth, newHeight, false);
            image.resizeSubRectTo(0, 0, width, height, resized);
            image.close();
            return resized;
        } catch (RuntimeException ex) {
            if (resized != null) {
                resized.close();
            }
            return image;
        }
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
                        // The GPU texture is complete now; drop the CPU-side copy so hundreds
                        // of mod logos do not stay in native memory forever.
                        this.setPixels(null);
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
