package dev.tridentassist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persisted local configuration.
 *
 * <p>The activation key itself is intentionally not duplicated here: it is a regular
 * Minecraft key binding and is therefore stored and edited by Minecraft itself
 * (Options -> Controls -> Key Binds, persisted in {@code options.txt}).</p>
 */
public final class TridentAssistConfig {
	private static final String FILE_NAME = "trident-cooldown-assist.json";

	/** How the next automatic use is scheduled after a release. */
	public enum ReUseMode {
		/** Wait until the server-reported riptide spin is over, then apply the optional delay. */
		PERFECT,
		/** Start the next charge immediately after the release. */
		SPAM
	}

	/** Show the small "Trident Assist: ON/OFF" overlay. */
	public boolean showStatus = true;

	/** Start with the assist enabled after the game launched. Default: off. */
	public boolean autoEnableOnStart = false;

	/** Verbose logging plus an extra HUD line. Default: off. */
	public boolean debug = false;

	/**
	 * Extra client ticks to wait after the vanilla 10 tick charge before releasing.
	 * 0 is the earliest possible value. Raise it only on servers with heavy tick lag,
	 * where the server can count fewer ticks than the client.
	 */
	public int releaseMarginTicks = 0;

	/** Re-use strategy. Default: wait for the real spin cooldown. */
	public ReUseMode mode = ReUseMode.PERFECT;

	/** Whether the configured extra delay is applied in {@link ReUseMode#PERFECT}. */
	public boolean delayEnabled = true;

	/**
	 * Wait time between two automatic uses. The unit is selected by
	 * {@link #repeatDelayUnit}. Only used in {@link ReUseMode#PERFECT} while
	 * {@link #delayEnabled} is true.
	 */
	public double repeatDelay = 0.0;

	/** Either {@code "ticks"} or {@code "seconds"}. */
	public String repeatDelayUnit = "ticks";

	/** Whether the breaking protection may disable the assist. */
	public boolean durabilityProtection = true;

	/**
	 * Disable the assist when a held riptide trident has this much durability or
	 * less. 0 disables the threshold. Default: 25.
	 */
	public int minDurability = 25;

	public static TridentAssistConfig load(Logger logger) {
		Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
		Gson gson = new GsonBuilder().setPrettyPrinting().create();
		TridentAssistConfig config = new TridentAssistConfig();

		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				TridentAssistConfig read = gson.fromJson(reader, TridentAssistConfig.class);
				if (read != null) {
					config = read;
				}
			} catch (Exception exception) {
				logger.warn("Konfiguration {} konnte nicht gelesen werden, verwende Standardwerte.", path, exception);
			}
		}

		config.sanitize();
		config.save(logger);

		return config;
	}

	/** Writes the current values to {@code config/trident-cooldown-assist.json}. */
	public void save(Logger logger) {
		sanitize();
		Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
		Gson gson = new GsonBuilder().setPrettyPrinting().create();

		try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			gson.toJson(this, writer);
		} catch (IOException exception) {
			logger.warn("Konfiguration {} konnte nicht geschrieben werden.", path, exception);
		}
	}

	/**
	 * Converts the configured repeat delay to whole client ticks. Seconds are
	 * converted with the vanilla rate of 20 ticks per second.
	 */
	public int repeatDelayTicks() {
		if (mode != ReUseMode.PERFECT || !delayEnabled) {
			return 0;
		}

		double ticks = "seconds".equals(repeatDelayUnit) ? repeatDelay * 20.0 : repeatDelay;
		return (int) Math.round(Math.max(0.0, Math.min(72000.0, ticks)));
	}

	/** Whether the breaking protection is currently active. */
	public boolean isDurabilityProtectionActive() {
		return durabilityProtection && minDurability > 0;
	}

	/** Effective delay in ticks, shown by the configuration screen. */
	public int effectiveDelayTicks() {
		return mode == ReUseMode.PERFECT ? repeatDelayTicks() : 0;
	}

	void sanitize() {
		if (mode == null) {
			mode = ReUseMode.PERFECT;
		}

		if (releaseMarginTicks < 0) {
			releaseMarginTicks = 0;
		} else if (releaseMarginTicks > 10) {
			releaseMarginTicks = 10;
		}

		if ("seconds".equalsIgnoreCase(repeatDelayUnit)) {
			repeatDelayUnit = "seconds";
			repeatDelay = Math.min(repeatDelay, 3600.0);
		} else {
			repeatDelayUnit = "ticks";
			repeatDelay = Math.min(repeatDelay, 72000.0);
		}

		if (repeatDelay < 0.0) {
			repeatDelay = 0.0;
		}

		if (minDurability < 0) {
			minDurability = 0;
		} else if (minDurability > 1000) {
			minDurability = 1000;
		}

		if (Double.isNaN(repeatDelay) || Double.isInfinite(repeatDelay)) {
			repeatDelay = 0.0;
		}
	}
}
