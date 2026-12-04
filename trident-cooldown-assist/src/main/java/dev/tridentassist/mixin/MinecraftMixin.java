package dev.tridentassist.mixin;

import dev.tridentassist.TridentAssistClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Narrow client mixin, only used because vanilla forces a release of any item use
 * whose physical use key is not held:
 *
 * <pre>
 * Minecraft#handleKeybinds()  (26.1.2)
 *     if (player.isUsingItem() &amp;&amp; !options.keyUse.isDown())
 *         gameMode.releaseUsingItem(player);
 * </pre>
 *
 * <p>An automatic charge would therefore be cancelled one tick after the server
 * confirmed it. This redirect skips exactly that one call while the assist owns the
 * use; every other input handling of {@code handleKeybinds()} still runs. The actual
 * release is sent by {@link dev.tridentassist.AssistController} through the normal
 * {@link MultiPlayerGameMode#releaseUsingItem(Player)} method, so all server-side
 * validation remains in place.</p>
 *
 * <p>Target method documented for Minecraft 26.1.2 (official Mojang mappings):
 * {@code net.minecraft.client.Minecraft#handleKeybinds()V}.</p>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Redirect(
			method = "handleKeybinds",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V"
			)
	)
	private void tridentassist$keepAssistedUseActive(MultiPlayerGameMode gameMode, Player player) {
		if (!TridentAssistClient.shouldBlockVanillaRelease()) {
			gameMode.releaseUsingItem(player);
		}
	}
}
