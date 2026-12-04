package dev.tridentassist;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Drives the automatic riptide activation.
 *
 * <p>Vanilla mechanics verified against the decompiled Minecraft 26.1.2 sources:</p>
 * <ul>
 *     <li>{@code TridentItem.use} only starts the charge if the trident has a positive
 *     riptide spin strength and the player is in water or rain.</li>
 *     <li>{@code TridentItem.releaseUsing} launches the riptide only after
 *     {@link TridentItem#THROW_THRESHOLD_TIME} (10) ticks of charge, and only while the
 *     player is still in water or rain, not a passenger and the item is not about to
 *     break.</li>
 *     <li>26.1.2 has <b>no item cooldown on tridents</b>. The actual gates are the
 *     10 tick charge, the server-side "using item" flag and the 20 tick spin attack.
 *     Any cooldown that does exist (server changes, other items) is still respected
 *     through {@link net.minecraft.world.item.ItemCooldowns}.</li>
 * </ul>
 *
 * <p>Important client detail: {@code LocalPlayer.isUsingItem()} is a local prediction
 * flag, not the server state. Therefore the charge is timed from the <em>synced</em>
 * using flag, which {@code LocalPlayerMixin} forwards here. The local counter can only
 * start after the server started the use, so releasing after 10 observed ticks is the
 * earliest tick that is safe on a stable connection. The optional
 * {@code releaseMarginTicks} covers servers whose tick loop lags behind the client.</p>
 */
public final class AssistController {
	private static final Logger LOGGER = LoggerFactory.getLogger("trident-cooldown-assist");

	/** Give up waiting for the server to confirm a use after this many client ticks. */
	private static final int USE_CONFIRM_TIMEOUT_TICKS = 40;
	private static final int MIN_BACKOFF_TICKS = 20;
	private static final int MAX_BACKOFF_TICKS = 200;
	/** Upper bound to wait for the server-synced spin flag after a release. */
	private static final int SPIN_CONFIRM_TIMEOUT_TICKS = 20;

	private final TridentAssistConfig config;

	private boolean enabled;
	/** Server-synced "using item" flag of the local player. */
	private boolean serverUsing;
	/** Client tick at which the server-synced using flag turned true, or -1. */
	private int serverUseConfirmedTick = -1;
	/** True while the active use was started by the assist. */
	private boolean ownedUse;
	/** True after the use packet was sent until the server confirms it. */
	private boolean awaitingServerConfirmation;
	/** True once the release packet for the current use has been sent. */
	private boolean releaseSent;
	/** Client tick at which an unconfirmed use was sent, or -1. */
	private int pendingUseTick = -1;
	/** Perfect mode: wait for the server-synced riptide spin after a release. */
	private boolean spinWaitActive;
	private boolean spinObserved;
	private int spinWaitStartTick = -1;
	/** Hand used for the assist-started use. */
	private InteractionHand managedHand;
	private int nextAttemptTick;
	private int backoffTicks = MIN_BACKOFF_TICKS;
	private int tick;
	private LocalPlayer lastPlayer;
	private ClientLevel lastLevel;
	private String state = "idle";
	private int useAttempts;
	private int releaseCount;
	private int lastReleaseTick = -1;
	private int lastReleaseChargeTicks = -1;
	private String lastReleaseReason = "";

	public AssistController(TridentAssistConfig config) {
		this.config = config;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean value) {
		enabled = value;
		ownedUse = false;
		awaitingServerConfirmation = false;
		pendingUseTick = -1;
		releaseSent = false;
		serverUseConfirmedTick = -1;
		clearSpinWait();
		setState(value ? "enabled" : "disabled");
	}

	/** Handles one press of the toggle key. */
	public void toggle(Minecraft minecraft) {
		if (enabled) {
			enabled = false;
			cancelOwnedUse(minecraft);
			setState("disabled");
		} else {
			LocalPlayer player = minecraft.player;
			int lowestDurability = player != null ? lowestRiptideDurability(player) : -1;

			if (config.isDurabilityProtectionActive() && lowestDurability >= 0
					&& lowestDurability <= config.minDurability) {
				setState("breaking protection (" + lowestDurability + " durability)");
				notifyBreakingProtection(minecraft, lowestDurability);
				return;
			}

			enabled = true;
			ownedUse = false;
			awaitingServerConfirmation = false;
			pendingUseTick = -1;
			releaseSent = false;
			backoffTicks = MIN_BACKOFF_TICKS;
			nextAttemptTick = tick;
			clearSpinWait();
			setState("enabled");
		}
	}

	/**
	 * Called from {@code LocalPlayerMixin} whenever the server-synced living entity
	 * flags of the local player changed. This is the authoritative "server is using an
	 * item" signal available to the client.
	 */
	public void onServerUsingChanged(boolean using) {
		if (using == serverUsing) {
			return; // other living-entity flag updates must not restart the charge timer
		}

		if (using) {
			serverUsing = true;
			serverUseConfirmedTick = tick;

			if (awaitingServerConfirmation) {
				awaitingServerConfirmation = false;
				pendingUseTick = -1;
				ownedUse = true;
			}
		} else {
			serverUsing = false;
			serverUseConfirmedTick = -1;
			releaseSent = false;
			awaitingServerConfirmation = false;
			pendingUseTick = -1;
		}
	}

	public void tick(Minecraft minecraft) {
		tick++;

		if (minecraft.player != lastPlayer || minecraft.level != lastLevel) {
			resetAll();
			lastPlayer = minecraft.player;
			lastLevel = minecraft.level;
			setState("context changed");
		}

		if (!enabled) {
			return;
		}

		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.level == null || minecraft.gameMode == null) {
			resetAll();
			return;
		}

		// Never inject input while a screen is open; an active charge simply continues.
		if (minecraft.screen != null) {
			return;
		}

		if (!player.isAlive() || player.isSpectator()) {
			resetRuntime();
			serverUsing = false;
			setState("player unavailable");
			return;
		}

		int lowestDurability = lowestRiptideDurability(player);
		if (config.isDurabilityProtectionActive() && lowestDurability >= 0
				&& lowestDurability <= config.minDurability) {
			disableForDurability(minecraft, lowestDurability);
			return;
		}

		if (serverUsing) {
			handleServerUse(minecraft, player);
			return;
		}

		// Server is not using an item.
		if (awaitingServerConfirmation) {
			if (tick - pendingUseTick <= USE_CONFIRM_TIMEOUT_TICKS) {
				return;
			}

			awaitingServerConfirmation = false;
			ownedUse = false;
			pendingUseTick = -1;
			releaseSent = false;

			if (player.isUsingItem()) {
				minecraft.gameMode.releaseUsingItem(player);
			}

			backOff("server did not confirm use");
			return;
		}

		releaseSent = false;
		ownedUse = false;
		serverUseConfirmedTick = -1;

		if (config.mode == TridentAssistConfig.ReUseMode.PERFECT && spinWaitActive) {
			if (player.isAutoSpinAttack()) {
				spinObserved = true;
				setState("waiting for spin cooldown");
				return;
			}

			if (!spinObserved && tick - spinWaitStartTick < SPIN_CONFIRM_TIMEOUT_TICKS) {
				setState("waiting for spin confirmation");
				return;
			}

			spinWaitActive = false;
			setState("spin cooldown finished");
		}

		if (player.isUsingItem()) {
			// A local prediction or manual use the server has not confirmed yet.
			return;
		}

		InteractionHand hand = selectReadyHand(player);

		if (hand == null) {
			setState(describeUnavailable(player));
			return;
		}

		if (!isEnvironmentValid(player)) {
			setState("not in water or rain");
			return;
		}

		if (player.isHandsBusy()) {
			setState("hands busy");
			return;
		}

		if (tick < nextAttemptTick) {
			return;
		}

		InteractionResult result = minecraft.gameMode.useItem(player, hand);

		if (result.consumesAction()) {
			ownedUse = true;
			awaitingServerConfirmation = true;
			pendingUseTick = tick;
			managedHand = hand;
			releaseSent = false;
			backoffTicks = MIN_BACKOFF_TICKS;
			useAttempts++;

			if (config.debug) {
				LOGGER.info("[debug] use #{} sent at tick {} ({})", useAttempts, tick, handName(hand));
			}

			setState("use sent (" + handName(hand) + ")");
		} else {
			backOff("use rejected locally");
		}
	}

	private void handleServerUse(Minecraft minecraft, LocalPlayer player) {
		if (releaseSent) {
			return; // release is on its way; wait for the server to report "not using"
		}

		if (!ownedUse) {
			// A manual use is only managed when it really is a riptide trident; food,
			// shields or other uses are never released by the assist.
			if (!player.isUsingItem() || !isRiptideTrident(player.getUseItem(), player)) {
				return;
			}
		}

		if (serverUseConfirmedTick < 0) {
			// Conservative fallback (for example when enabling in the middle of a use).
			serverUseConfirmedTick = tick;
		}

		ItemStack stack = ownedUse && managedHand != null
				? player.getItemInHand(managedHand)
				: player.getUseItem();

		if (!isRiptideTrident(stack, player)) {
			if (ownedUse) {
				// The item changed; never release an unrelated use.
				ownedUse = false;
				setState("used item changed");
			}
			return;
		}

		if (!isEnvironmentValid(player)) {
			if (ownedUse) {
				release(minecraft, player, "left water/rain");
			}
			return;
		}

		if (player.getCooldowns().isOnCooldown(stack)) {
			if (ownedUse) {
				release(minecraft, player, "cooldown became active");
			}
			return;
		}

		int requiredTicks = TridentItem.THROW_THRESHOLD_TIME + config.releaseMarginTicks;

		if (tick - serverUseConfirmedTick >= requiredTicks) {
			release(minecraft, player, "server-confirmed charge complete");
		}
	}

	private void release(Minecraft minecraft, LocalPlayer player, String reason) {
		int confirmedTicks = serverUseConfirmedTick >= 0 ? tick - serverUseConfirmedTick : -1;

		releaseCount++;
		lastReleaseTick = tick;
		lastReleaseChargeTicks = confirmedTicks;
		lastReleaseReason = reason;

		if (config.debug) {
			LOGGER.info("[debug] release #{} at client tick {} after {} confirmed charge ticks ({})",
					releaseCount, tick, confirmedTicks, reason);
		}

		minecraft.gameMode.releaseUsingItem(player);

		releaseSent = true;
		ownedUse = false;
		awaitingServerConfirmation = false;
		pendingUseTick = -1;
		serverUseConfirmedTick = -1;
		nextAttemptTick = tick + config.repeatDelayTicks();
		backoffTicks = MIN_BACKOFF_TICKS;

		if (config.mode == TridentAssistConfig.ReUseMode.PERFECT) {
			spinWaitActive = true;
			spinObserved = false;
			spinWaitStartTick = tick;
		} else {
			clearSpinWait();
		}
		setState("release after " + confirmedTicks + " confirmed ticks (" + reason + ")");
	}

	private void cancelOwnedUse(Minecraft minecraft) {
		boolean wasOwned = ownedUse || awaitingServerConfirmation;
		ownedUse = false;
		awaitingServerConfirmation = false;
		pendingUseTick = -1;
		releaseSent = false;

		if (!wasOwned || minecraft.player == null || minecraft.gameMode == null) {
			return;
		}

		LocalPlayer player = minecraft.player;

		if (player.isUsingItem() && !isRiptideTrident(player.getUseItem(), player)) {
			return;
		}

		minecraft.gameMode.releaseUsingItem(player);
		LOGGER.info("Trident Assist deaktiviert: laufende automatische Nutzung beendet.");
	}

	/** Lowest remaining durability of any held riptide trident, or -1. */
	private int lowestRiptideDurability(LocalPlayer player) {
		int lowest = Integer.MAX_VALUE;

		for (InteractionHand hand : InteractionHand.values()) {
			ItemStack stack = player.getItemInHand(hand);
			if (isRiptideTrident(stack, player)) {
				lowest = Math.min(lowest, stack.getMaxDamage() - stack.getDamageValue());
			}
		}

		return lowest == Integer.MAX_VALUE ? -1 : lowest;
	}

	/** Stops every assist-owned use and disables the assist once the trident is low. */
	private void disableForDurability(Minecraft minecraft, int remainingDurability) {
		LOGGER.warn("Breaking-Schutz: Sog-Dreizack hat nur noch {} Haltbarkeit; Assistent deaktiviert.",
				remainingDurability);

		// Release first: setEnabled() clears the ownership flags.
		cancelOwnedUse(minecraft);
		setEnabled(false);
		setState("breaking protection (" + remainingDurability + " durability)");
		notifyBreakingProtection(minecraft, remainingDurability);
	}

	private void notifyBreakingProtection(Minecraft minecraft, int remainingDurability) {
		if (minecraft.player != null) {
			minecraft.gui.setOverlayMessage(
					Component.translatable("message.tridentassist.breaking_protection", remainingDurability),
					false);
		}
	}

	private InteractionHand selectReadyHand(LocalPlayer player) {
		for (InteractionHand hand : InteractionHand.values()) {
			ItemStack stack = player.getItemInHand(hand);
			if (isRiptideTrident(stack, player)
					&& !stack.nextDamageWillBreak()
					&& !player.getCooldowns().isOnCooldown(stack)) {
				return hand;
			}
		}

		return null;
	}

	private String describeUnavailable(LocalPlayer player) {
		boolean riptideTrident = false;
		boolean cooldown = false;
		boolean aboutToBreak = false;

		for (InteractionHand hand : InteractionHand.values()) {
			ItemStack stack = player.getItemInHand(hand);
			if (!isRiptideTrident(stack, player)) {
				continue;
			}

			riptideTrident = true;
			cooldown |= player.getCooldowns().isOnCooldown(stack);
			aboutToBreak |= stack.nextDamageWillBreak();
		}

		if (!riptideTrident) {
			return "no riptide trident";
		}
		if (cooldown) {
			return "item cooldown";
		}
		if (aboutToBreak) {
			return "trident about to break";
		}
		return "no usable hand";
	}

	private boolean isEnvironmentValid(LocalPlayer player) {
		return player.isInWaterOrRain() && !player.isPassenger();
	}

	private static boolean isRiptideTrident(ItemStack stack, LivingEntity user) {
		return !stack.isEmpty()
				&& stack.getItem() instanceof TridentItem
				&& EnchantmentHelper.getTridentSpinAttackStrength(stack, user) > 0.0F;
	}

	private static String handName(InteractionHand hand) {
		return hand == InteractionHand.MAIN_HAND ? "main hand" : "off hand";
	}

	private void backOff(String reason) {
		nextAttemptTick = tick + backoffTicks;
		backoffTicks = Math.min(MAX_BACKOFF_TICKS, backoffTicks * 2);
		setState(reason + " (retry in " + (nextAttemptTick - tick) + " ticks)");
	}

	private void resetRuntime() {
		ownedUse = false;
		awaitingServerConfirmation = false;
		releaseSent = false;
		pendingUseTick = -1;
		serverUseConfirmedTick = -1;
		managedHand = null;
		nextAttemptTick = tick;
		backoffTicks = MIN_BACKOFF_TICKS;
		clearSpinWait();
	}

	private void clearSpinWait() {
		spinWaitActive = false;
		spinObserved = false;
		spinWaitStartTick = -1;
	}

	private void resetAll() {
		resetRuntime();
		serverUsing = false;
	}

	private void setState(String newState) {
		if (newState.equals(state)) {
			return;
		}

		state = newState;

		if (config.debug) {
			LOGGER.info("[debug] {}", state);
		}
	}

	/**
	 * While the assist owns an active use, vanilla's "use key is not held" release must
	 * not run, otherwise the automatic charge would be cancelled on the next tick.
	 */
	public boolean shouldSuppressVanillaRelease() {
		return enabled && (ownedUse || awaitingServerConfirmation || releaseSent);
	}

	/** Diagnostics used by the in-game self test and the debug HUD. */
	public int useAttempts() {
		return useAttempts;
	}

	public int releaseCount() {
		return releaseCount;
	}

	public int lastReleaseTick() {
		return lastReleaseTick;
	}

	public int lastReleaseChargeTicks() {
		return lastReleaseChargeTicks;
	}

	public String lastReleaseReason() {
		return lastReleaseReason;
	}

	/** Server-confirmed charge ticks of the current use, or 0. */
	public int serverChargeTicks() {
		return serverUsing && serverUseConfirmedTick >= 0 ? tick - serverUseConfirmedTick : 0;
	}

	public boolean isServerUsing() {
		return serverUsing;
	}

	/** Short diagnostics line for the debug HUD. */
	public String debugLine(Minecraft minecraft) {
		int charge = serverUsing && serverUseConfirmedTick >= 0 ? tick - serverUseConfirmedTick : 0;
		return state + " | t=" + tick + " | charge=" + charge
				+ " | serverUsing=" + serverUsing + " | mode=" + config.mode
				+ " | delay=" + config.effectiveDelayTicks() + "t"
				+ " | next=" + nextAttemptTick;
	}
}
