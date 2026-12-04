package dev.tridentassist.mixin;

import dev.tridentassist.TridentAssistClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forwards the server-synced "using item" flag of the local player to the assist.
 *
 * <p>Target method documented for Minecraft 26.1.2:
 * {@code net.minecraft.client.player.LocalPlayer#onSyncedDataUpdated(EntityDataAccessor)V}.
 * The injection is read-only and only observes; it does not change vanilla behaviour.</p>
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
	@Inject(method = "onSyncedDataUpdated", at = @At("TAIL"))
	private void tridentassist$onSyncedDataUpdated(EntityDataAccessor<?> accessor, CallbackInfo callbackInfo) {
		if (accessor != LivingEntityAccessor.tridentassist$flags()) {
			return;
		}

		LocalPlayer player = (LocalPlayer) (Object) this;
		byte flags = player.getEntityData().get(LivingEntityAccessor.tridentassist$flags());
		TridentAssistClient.onServerUsingFlagChanged((flags & 1) != 0);
	}
}
