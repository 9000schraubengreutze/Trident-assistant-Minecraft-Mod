package dev.tridentassist;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint of the Trident Cooldown Assist.
 *
 * <p>The mod is deliberately client-only: it never changes server rules, never sends
 * hand-built packets and never touches item cooldowns. It only drives the same local
 * item-use path that a right click would drive.</p>
 */
public final class TridentAssistClient implements ClientModInitializer {
	public static final String MOD_ID = "tridentassist";

	private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/**
	 * Own key category so the binding shows up in Options -> Controls -> Key Binds
	 * under a dedicated, translatable heading.
	 */
	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

	private static TridentAssistConfig config;
	private static AssistController controller;
	private static KeyMapping toggleKey;
	private static KeyMapping configKey;

	@Override
	public void onInitializeClient() {
		config = TridentAssistConfig.load(LOGGER);
		controller = new AssistController(config);

		if (config.autoEnableOnStart) {
			controller.setEnabled(true);
		}

		toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.tridentassist.toggle",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_V,
				CATEGORY
		));

		configKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.tridentassist.config",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_O,
				CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (toggleKey.consumeClick()) {
				controller.toggle(client);
			}

			if (configKey.consumeClick() && client.screen == null) {
				client.setScreen(new TridentAssistConfigScreen(controller, config));
			}

			controller.tick(client);
		});

		HudElementRegistry.attachElementAfter(
				VanillaHudElements.BOSS_BAR,
				Identifier.fromNamespaceAndPath(MOD_ID, "status"),
				new TridentAssistHud(controller, config)
		);

		LOGGER.info("Trident Cooldown Assist bereit (clientseitig, Minecraft 26.1.2).");
	}

	/**
	 * Used by {@code MinecraftMixin}. Vanilla releases any active item use as soon as
	 * the physical use key is not held; that would cancel every automatic use after
	 * one tick. While the assist owns the active use (or its release is still being
	 * confirmed by the server) that single vanilla release call is skipped.
	 *
	 * <p>Server-side validation is untouched: the release is still sent by the
	 * controller at the correct tick through {@code MultiPlayerGameMode}.</p>
	 */
	public static boolean shouldBlockVanillaRelease() {
		return controller != null && controller.shouldSuppressVanillaRelease();
	}

	/** Called by {@code LocalPlayerMixin} with the server-synced using flag. */
	public static void onServerUsingFlagChanged(boolean using) {
		if (controller != null) {
			controller.onServerUsingChanged(using);
		}
	}

	/** Persists the current config after the configuration screen closed. */
	public static void saveConfig() {
		if (config != null) {
			config.save(LOGGER);
		}
	}
}
