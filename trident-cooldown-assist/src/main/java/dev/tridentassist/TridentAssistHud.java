package dev.tridentassist;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

/**
 * Small, unobtrusive status line in the top left corner.
 *
 * <p>Attached after the vanilla boss bar, so it inherits vanilla's usual HUD render
 * condition (including the F1 "hide HUD" option).</p>
 */
public final class TridentAssistHud implements HudElement {
	private static final int X = 4;
	private static final int Y = 4;
	private static final int LINE_HEIGHT = 12;
	private static final int TEXT_ON = 0xFF55FF55;
	private static final int TEXT_OFF = 0xFFB0B0B0;
	private static final int TEXT_DEBUG = 0xFFCCCCCC;
	private static final int BACKGROUND = 0x90000000;

	private final AssistController controller;
	private final TridentAssistConfig config;

	public TridentAssistHud(AssistController controller, TridentAssistConfig config) {
		this.controller = controller;
		this.config = config;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!config.showStatus) {
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null || minecraft.font == null) {
			return;
		}

		boolean on = controller.isEnabled();
		Component status = Component.literal("Trident Assist: " + (on ? "ON" : "OFF"));
		drawLine(graphics, minecraft, status, Y, on ? TEXT_ON : TEXT_OFF);

		if (config.debug) {
			Component debug = Component.literal(controller.debugLine(minecraft));
			drawLine(graphics, minecraft, debug, Y + LINE_HEIGHT, TEXT_DEBUG);
		}
	}

	private void drawLine(GuiGraphicsExtractor graphics, Minecraft minecraft, Component text, int y, int color) {
		int width = minecraft.font.width(text);
		graphics.fill(X - 2, y - 2, X + width + 2, y + 9, BACKGROUND);
		graphics.text(minecraft.font, text, X, y, color, true);
	}
}
