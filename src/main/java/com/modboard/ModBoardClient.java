package com.modboard;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * Client entry point. Replaces NeoForge's "Mods" buttons on the title screen and the pause
 * menu with buttons opening our full-screen mod menu, and exposes the standard config screen
 * for this mod's own settings.
 */
@Mod(value = ModBoardMod.MOD_ID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = ModBoardMod.MOD_ID, value = Dist.CLIENT)
public final class ModBoardClient {
    public ModBoardClient(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof TitleScreen) && !(screen instanceof PauseScreen)) {
            return;
        }

        // Collect first: we modify the listener list while iterating over this snapshot.
        List<GuiEventListener> listeners = new ArrayList<>(event.getListenersList());
        for (GuiEventListener listener : listeners) {
            if (listener instanceof Button button && isModsButton(button)) {
                int x = button.getX();
                int y = button.getY();
                int width = button.getWidth();
                int height = button.getHeight();
                Component label = button.getMessage();
                var tooltip = button.getTooltip();

                event.removeListener(button);
                Button replacement = Button.builder(label, b -> Minecraft.getInstance().setScreen(new ModBoardScreen(screen)))
                        .bounds(x, y, width, height)
                        .tooltip(tooltip)
                        .build();
                event.addListener(replacement);
            }
        }
    }

    private static boolean isModsButton(Button button) {
        Component message = button.getMessage();
        if (message.getContents() instanceof TranslatableContents translatable
                && "fml.menu.mods".equals(translatable.getKey())) {
            return true;
        }
        return button.getClass().getName().endsWith(".ModsButton");
    }
}
