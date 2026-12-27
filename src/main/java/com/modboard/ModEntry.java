package com.modboard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.client.resources.language.I18n;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.fml.i18n.MavenVersionTranslator;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforgespi.language.IModInfo;

/**
 * Everything the UI needs to know about one loaded mod. Built once when the menu opens.
 */
public final class ModEntry {
    /** Loader / game internals that should not clutter the mod list. */
    private static final Set<String> HIDDEN_MODS = Set.of(
            "minecraft", "neoforge", "fml", "forge", "javafml", "lowcodefml"
    );

    private final ModContainer container;
    private final IModInfo info;
    private final String id;
    private final String displayName;
    private final String sortName;
    private final String description;
    private final String previewText;
    private final String version;
    private final String authors;
    private final String credits;
    private final String license;
    private final String url;
    private final int accent;
    private final boolean customConfigScreen;
    private final boolean neoForgeConfigs;
    private final List<String> configFiles;

    private ModEntry(ModContainer container) {
        this.container = container;
        this.info = container.getModInfo();
        this.id = info.getModId();
        this.displayName = cleanName(info.getDisplayName(), id);
        this.sortName = ModText.stripFormatting(this.displayName).toLowerCase(Locale.ROOT);
        this.accent = UiTheme.accentFor(id);

        String rawDescription = localizedDescription(info);
        this.description = ModText.cleanDescription(rawDescription);
        this.previewText = ModText.singleLine(this.description);

        this.version = versionString(info);

        String authorsElement = configElement(info, "authors");
        String creditsElement = configElement(info, "credits");
        this.authors = ModText.singleLine(authorsElement);
        this.credits = ModText.singleLine(creditsElement);
        this.license = ModText.singleLine(licenseOf(info));
        this.url = ModText.singleLine(configElement(info, "displayURL"));

        this.customConfigScreen = detectCustomConfigScreen(container);
        this.neoForgeConfigs = detectNeoForgeConfigs(id);
        this.configFiles = (customConfigScreen || neoForgeConfigs) ? List.of() : findConfigFiles(id);
    }

    public static List<ModEntry> loadAll() {
        List<ModEntry> entries = new ArrayList<>();
        for (ModContainer container : ModList.get().getSortedMods()) {
            IModInfo info = container.getModInfo();
            if (info == null || HIDDEN_MODS.contains(info.getModId())) {
                continue;
            }
            try {
                entries.add(new ModEntry(container));
            } catch (RuntimeException ex) {
                ModBoardMod.LOGGER.warn("Failed to read metadata for mod {}", info.getModId(), ex);
            }
        }
        return List.copyOf(entries);
    }

    public ModContainer container() {
        return container;
    }

    public IModInfo info() {
        return info;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String sortName() {
        return sortName;
    }

    public String description() {
        return description;
    }

    /** Description collapsed into a single line, used for card previews. */
    public String previewText() {
        return previewText;
    }

    public String version() {
        return version;
    }

    public String authors() {
        return authors;
    }

    public String credits() {
        return credits;
    }

    public String license() {
        return license;
    }

    public String url() {
        return url;
    }

    public int accent() {
        return accent;
    }

    public boolean hasCustomConfigScreen() {
        return customConfigScreen;
    }

    public boolean hasNeoForgeConfigs() {
        return neoForgeConfigs;
    }

    public boolean hasConfigScreen() {
        return customConfigScreen || neoForgeConfigs;
    }

    /** Config files that seem to belong to this mod (only scanned when no screen is registered). */
    public List<String> configFiles() {
        return configFiles;
    }

    public boolean matches(String queryLower) {
        if (queryLower.isEmpty()) {
            return true;
        }
        return sortName.contains(queryLower)
                || id.toLowerCase(Locale.ROOT).contains(queryLower)
                || description.toLowerCase(Locale.ROOT).contains(queryLower);
    }

    public static Comparator<ModEntry> comparator(ModBoardConfig.SortMode mode) {
        Comparator<ModEntry> byName = Comparator.comparing(ModEntry::sortName).thenComparing(ModEntry::id);
        return switch (mode) {
            case NAME_ASC -> byName;
            case NAME_DESC -> Comparator.comparing(ModEntry::sortName).thenComparing(ModEntry::id).reversed();
            case CONFIG_FIRST -> Comparator.comparing((ModEntry m) -> !m.hasConfigScreen()).thenComparing(byName);
        };
    }

    // ---------------------------------------------------------------------
    // Metadata helpers
    // ---------------------------------------------------------------------

    private static String cleanName(@Nullable String displayName, String fallbackId) {
        String cleaned = ModText.stripFormatting(displayName).trim();
        return cleaned.isEmpty() ? fallbackId : cleaned;
    }

    private static String localizedDescription(IModInfo info) {
        String id = info.getModId();
        // Fabric ModBoard convention and NeoForge's own mod list convention.
        String[] keys = {
                "modmenu.descriptionTranslation." + id,
                "fml.menu.mods.info.description." + id
        };
        for (String key : keys) {
            try {
                if (I18n.exists(key)) {
                    String translated = I18n.get(key);
                    if (translated != null && !translated.isBlank()) {
                        return translated;
                    }
                }
            } catch (RuntimeException ignored) {
                // Language manager not ready - fall through to the raw description.
            }
        }
        return info.getDescription();
    }

    private static String configElement(IModInfo info, String key) {
        try {
            Object value = info.getConfig().getConfigElement(key).orElse(null);
            return value == null ? "" : String.valueOf(value);
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private static String licenseOf(IModInfo info) {
        try {
            return info.getOwningFile() == null ? "" : info.getOwningFile().getLicense();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private static String versionString(IModInfo info) {
        try {
            String translated = MavenVersionTranslator.artifactVersionToString(info.getVersion());
            if (translated != null && !translated.isBlank()) {
                return translated;
            }
        } catch (RuntimeException ignored) {
            // Fall through to toString().
        }
        return info.getVersion() == null ? "" : info.getVersion().toString();
    }

    private static boolean detectCustomConfigScreen(ModContainer container) {
        try {
            return container.getCustomExtension(IConfigScreenFactory.class).isPresent();
        } catch (RuntimeException ex) {
            ModBoardMod.LOGGER.debug("Failed to query config screen factory for {}", container.getModId(), ex);
            return false;
        }
    }

    private static boolean detectNeoForgeConfigs(String modId) {
        try {
            return !ModConfigs.getModConfigs(modId).isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * Looks for files or folders named after the mod inside the config directory. Used only as a
     * hint in the details view for mods that do not expose an in-game settings screen.
     */
    private static List<String> findConfigFiles(String modId) {
        Path configDir = FMLPaths.CONFIGDIR.get();
        if (!Files.isDirectory(configDir)) {
            return List.of();
        }
        String id = modId.toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        try (Stream<Path> stream = Files.list(configDir)) {
            for (Path path : stream.toList()) {
                String name = path.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                boolean matches = lower.equals(id)
                        || lower.startsWith(id + ".")
                        || lower.startsWith(id + "-")
                        || lower.startsWith(id + "_");
                if (!matches) {
                    continue;
                }
                if (Files.isDirectory(path)) {
                    found.add(name + "/");
                } else if (Files.isRegularFile(path)) {
                    found.add(name);
                }
            }
        } catch (IOException ex) {
            ModBoardMod.LOGGER.debug("Could not scan config directory for {}", modId, ex);
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(found);
    }
}
