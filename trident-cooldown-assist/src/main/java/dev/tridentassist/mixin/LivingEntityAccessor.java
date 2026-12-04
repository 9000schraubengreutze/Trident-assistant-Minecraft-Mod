package dev.tridentassist.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read-only accessor for the synced living entity flags. Bit 0 of those flags is the
 * server's "using item" state; {@code LivingEntity#isUsingItem()} is overridden on the
 * client by {@code LocalPlayer} with a local prediction flag, so the raw synced value
 * is needed as the server-confirmed signal.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
	@Accessor("DATA_LIVING_ENTITY_FLAGS")
	static EntityDataAccessor<Byte> tridentassist$flags() {
		throw new AssertionError();
	}
}
