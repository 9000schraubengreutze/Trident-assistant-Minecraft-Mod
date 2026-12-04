package dev.tridentassist;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * In-game configuration screen, opened with the second key binding (default O).
 *
 * <p>All changes are applied to the live config instance immediately. The file is
 * written when the screen closes, so a crash while editing cannot leave a half
 * written configuration behind.</p>
 */
public final class TridentAssistConfigScreen extends Screen {
	private static final int PANEL_MAX_WIDTH = 440;
	private static final int PANEL_HEIGHT = 228;
	private static final int ROW_HEIGHT = 22;
	private static final int CONTROL_HEIGHT = 20;
	private static final int TEXT_COLOR = 0xFFE8E8E8;
	private static final int MUTED_COLOR = 0xFFA8A8A8;
	private static final int DISABLED_COLOR = 0xFF777777;
	private static final int ON_COLOR = 0xFF55FF55;
	private static final int OFF_COLOR = 0xFFB0B0B0;
	private static final int ACCENT_ON = 0xFF55FF55;
	private static final int ACCENT_OFF = 0xFF707070;

	private final AssistController controller;
	private final TridentAssistConfig config;

	private Button assistButton;
	private Button modeButton;
	private Button delayButton;
	private Button unitButton;
	private Button protectionButton;
	private Button doneButton;
	private EditBox delayField;
	private EditBox durabilityField;

	private int panelX;
	private int panelY;
	private int panelWidth;
	private int labelX;
	private int controlX;
	private int controlWidth;
	private int rowStart;
	private boolean syncing;

	public TridentAssistConfigScreen(AssistController controller, TridentAssistConfig config) {
		super(Component.translatable("screen.tridentassist.title"));
		this.controller = controller;
		this.config = config;
	}

	@Override
	protected void init() {
		assistButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
			controller.toggle(minecraft);
			refresh();
		}).bounds(0, 0, 150, CONTROL_HEIGHT).build());

		modeButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
			commitFields();
			config.mode = config.mode == TridentAssistConfig.ReUseMode.PERFECT
					? TridentAssistConfig.ReUseMode.SPAM
					: TridentAssistConfig.ReUseMode.PERFECT;
			refresh();
		}).bounds(0, 0, 150, CONTROL_HEIGHT).build());

		delayButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
			commitFields();
			config.delayEnabled = !config.delayEnabled;
			refresh();
		}).bounds(0, 0, 150, CONTROL_HEIGHT).build());

		delayField = addRenderableWidget(new EditBox(
				font, 0, 0, 100, CONTROL_HEIGHT,
				Component.translatable("screen.tridentassist.delay_value")));
		delayField.setMaxLength(10);
		delayField.setResponder(text -> {
			if (!syncing) {
				applyDelayInput(text);
				refresh();
			}
		});

		unitButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
			commitFields();
			toggleUnit();
		}).bounds(0, 0, 90, CONTROL_HEIGHT).build());

		protectionButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
			commitFields();
			config.durabilityProtection = !config.durabilityProtection;
			if (config.durabilityProtection && config.minDurability <= 0) {
				config.minDurability = 25;
			}
			syncFieldValues();
			refresh();
		}).bounds(0, 0, 150, CONTROL_HEIGHT).build());

		durabilityField = addRenderableWidget(new EditBox(
				font, 0, 0, 64, CONTROL_HEIGHT,
				Component.translatable("screen.tridentassist.durability_value")));
		durabilityField.setMaxLength(4);
		durabilityField.setResponder(text -> {
			if (!syncing) {
				applyDurabilityInput(text);
				refresh();
			}
		});

		doneButton = addRenderableWidget(Button.builder(
				Component.translatable("screen.tridentassist.done"),
				button -> onClose()
		).bounds(0, 0, 140, CONTROL_HEIGHT).build());

		layout();
		refresh();
		syncFieldValues();
	}

	@Override
	protected void repositionElements() {
		layout();
	}

	private void layout() {
		panelWidth = Math.min(PANEL_MAX_WIDTH, Math.max(280, width - 20));
		panelX = (width - panelWidth) / 2;
		panelY = Math.max(6, (height - PANEL_HEIGHT) / 2);

		labelX = panelX + 20;
		controlX = panelX + panelWidth / 2 + 12;
		controlWidth = panelX + panelWidth - 20 - controlX;
		rowStart = panelY + 68;

		if (assistButton == null) {
			return;
		}

		place(assistButton, 0, controlWidth);
		place(modeButton, 1, controlWidth);
		place(delayButton, 2, controlWidth);

		int delayWidth = Math.max(60, controlWidth * 45 / 100);
		int row3 = rowStart + 3 * ROW_HEIGHT;
		delayField.setX(controlX);
		delayField.setY(row3);
		delayField.setWidth(delayWidth);
		delayField.setHeight(CONTROL_HEIGHT);

		unitButton.setX(controlX + delayWidth + 6);
		unitButton.setY(row3);
		unitButton.setWidth(controlWidth - delayWidth - 6);
		unitButton.setHeight(CONTROL_HEIGHT);

		place(protectionButton, 4, controlWidth);

		int row5 = rowStart + 5 * ROW_HEIGHT;
		int durabilityWidth = Math.min(70, controlWidth);
		durabilityField.setX(controlX);
		durabilityField.setY(row5);
		durabilityField.setWidth(durabilityWidth);
		durabilityField.setHeight(CONTROL_HEIGHT);

		doneButton.setX((width - doneButton.getWidth()) / 2);
		doneButton.setY(panelY + PANEL_HEIGHT - 26);
	}

	private void place(Button button, int row, int width) {
		button.setX(controlX);
		button.setY(rowStart + row * ROW_HEIGHT);
		button.setWidth(width);
		button.setHeight(CONTROL_HEIGHT);
	}

	private void refresh() {
		if (assistButton == null) {
			return;
		}

		boolean enabled = controller.isEnabled();
		assistButton.setMessage(Component.translatable(
				"screen.tridentassist.assist",
				styled(enabled ? "screen.tridentassist.on" : "screen.tridentassist.off",
						enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY)));

		boolean perfect = config.mode == TridentAssistConfig.ReUseMode.PERFECT;
		modeButton.setMessage(Component.translatable(
				"screen.tridentassist.mode_button",
				styled(perfect ? "screen.tridentassist.mode.perfect" : "screen.tridentassist.mode.spam",
						perfect ? ChatFormatting.AQUA : ChatFormatting.GOLD)));

		boolean delayActive = perfect && config.delayEnabled;
		delayButton.active = perfect;
		delayButton.setMessage(perfect
				? Component.translatable(
						"screen.tridentassist.delay_button",
						styled(delayActive ? "screen.tridentassist.on" : "screen.tridentassist.off",
								delayActive ? ChatFormatting.GREEN : ChatFormatting.GRAY))
				: Component.translatable("screen.tridentassist.delay_button_spam"));

		delayField.setEditable(delayActive);
		delayField.active = delayActive;
		delayField.setTextColor(delayActive ? TEXT_COLOR : DISABLED_COLOR);
		unitButton.active = delayActive;

		unitButton.setMessage(Component.translatable("seconds".equals(config.repeatDelayUnit)
				? "screen.tridentassist.unit.seconds"
				: "screen.tridentassist.unit.ticks"));

		boolean protection = config.isDurabilityProtectionActive();
		protectionButton.active = true;
		protectionButton.setMessage(Component.translatable(
				"screen.tridentassist.protection_button",
				styled(protection ? "screen.tridentassist.on" : "screen.tridentassist.off",
						protection ? ChatFormatting.GREEN : ChatFormatting.GRAY)));

		durabilityField.setEditable(config.durabilityProtection);
		durabilityField.active = config.durabilityProtection;
		durabilityField.setTextColor(config.durabilityProtection ? TEXT_COLOR : DISABLED_COLOR);
	}

	private static Component styled(String key, ChatFormatting color) {
		return Component.translatable(key).withStyle(color);
	}

	private void toggleUnit() {
		int ticks = config.effectiveDelayTicks();

		if ("seconds".equals(config.repeatDelayUnit)) {
			config.repeatDelayUnit = "ticks";
			config.repeatDelay = ticks;
		} else {
			config.repeatDelayUnit = "seconds";
			config.repeatDelay = Math.round(ticks / 20.0 * 100.0) / 100.0;
		}

		syncFieldValues();
		refresh();
	}

	private void syncFieldValues() {
		syncing = true;
		try {
			delayField.setValue(formatDelay(config.repeatDelay));
			durabilityField.setValue(Integer.toString(config.minDurability));
		} finally {
			syncing = false;
		}
	}

	private void commitFields() {
		commitDelayField();
		commitDurabilityField();
	}

	private void commitDelayField() {
		double value = parseDecimal(delayField.getValue());

		if (Double.isNaN(value)) {
			value = config.repeatDelay;
		}

		if ("seconds".equals(config.repeatDelayUnit)) {
			config.repeatDelay = clamp(Math.round(value * 100.0) / 100.0, 0.0, 3600.0);
		} else {
			config.repeatDelay = clamp(Math.rint(value), 0.0, 72000.0);
		}

		syncing = true;
		try {
			delayField.setValue(formatDelay(config.repeatDelay));
		} finally {
			syncing = false;
		}
	}

	private void commitDurabilityField() {
		int value;

		try {
			value = Integer.parseInt(durabilityField.getValue().trim());
		} catch (NumberFormatException exception) {
			value = config.minDurability;
		}

		config.minDurability = Math.max(0, Math.min(1000, value));

		if (config.minDurability == 0) {
			config.durabilityProtection = false;
		}

		syncing = true;
		try {
			durabilityField.setValue(Integer.toString(config.minDurability));
		} finally {
			syncing = false;
		}
	}

	private void applyDelayInput(String text) {
		double value = parseDecimal(text);

		if (Double.isNaN(value)) {
			return;
		}

		if ("seconds".equals(config.repeatDelayUnit)) {
			config.repeatDelay = clamp(value, 0.0, 3600.0);
		} else {
			config.repeatDelay = clamp(Math.rint(value), 0.0, 72000.0);
		}
	}

	private void applyDurabilityInput(String text) {
		try {
			config.minDurability = Math.max(0, Math.min(1000, Integer.parseInt(text.trim())));
		} catch (NumberFormatException exception) {
			// Keep the last valid value while the field is being edited.
		}
	}

	private static double parseDecimal(String text) {
		if (text == null || text.isBlank()) {
			return Double.NaN;
		}

		try {
			return Double.parseDouble(text.trim().replace(',', '.'));
		} catch (NumberFormatException exception) {
			return Double.NaN;
		}
	}

	private static double clamp(double value, double min, double max) {
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			return min;
		}

		return Math.max(min, Math.min(max, value));
	}

	private static String formatDelay(double value) {
		if (Math.abs(value - Math.rint(value)) < 0.000_001) {
			return Long.toString(Math.round(value));
		}

		String text = String.format(Locale.ROOT, "%.2f", value);

		while (text.endsWith("0")) {
			text = text.substring(0, text.length() - 1);
		}

		if (text.endsWith(".")) {
			text = text.substring(0, text.length() - 1);
		}

		return text;
	}

	@Override
	public void removed() {
		commitFields();
		TridentAssistClient.saveConfig();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int bottom = panelY + PANEL_HEIGHT;
		graphics.fill(panelX, panelY, panelX + panelWidth, bottom, 0xE0101010);
		graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 2,
				controller.isEnabled() ? ACCENT_ON : ACCENT_OFF);
		graphics.fill(panelX, panelY, panelX + 1, bottom, 0xFF3C3C3C);
		graphics.fill(panelX + panelWidth - 1, panelY, panelX + panelWidth, bottom, 0xFF3C3C3C);
		graphics.fill(panelX, bottom - 1, panelX + panelWidth, bottom, 0xFF3C3C3C);

		Component title = getTitle();
		graphics.text(font, title, (width - font.width(title)) / 2, panelY + 10, 0xFFFFFFFF, true);

		boolean enabled = controller.isEnabled();
		Component status = Component.translatable(
				enabled ? "screen.tridentassist.status_on" : "screen.tridentassist.status_off");
		graphics.text(font, status, (width - font.width(status)) / 2, panelY + 28,
				enabled ? ON_COLOR : OFF_COLOR, true);

		Component hint = hintText();
		graphics.text(font, hint, (width - font.width(hint)) / 2, panelY + 46, MUTED_COLOR, false);

		drawLabel(graphics, "screen.tridentassist.label.assist", rowStart);
		drawLabel(graphics, "screen.tridentassist.label.mode", rowStart + ROW_HEIGHT);
		drawLabel(graphics, "screen.tridentassist.label.delay", rowStart + 2 * ROW_HEIGHT);
		drawLabel(graphics, "screen.tridentassist.label.delay_value", rowStart + 3 * ROW_HEIGHT);
		drawLabel(graphics, "screen.tridentassist.label.durability", rowStart + 4 * ROW_HEIGHT);
		drawLabel(graphics, "screen.tridentassist.label.durability_value", rowStart + 5 * ROW_HEIGHT);

		if (controlWidth >= 140) {
			Component durabilitySuffix = Component.translatable("screen.tridentassist.durability_suffix");
			graphics.text(font, durabilitySuffix, controlX + 76, rowStart + 5 * ROW_HEIGHT + 6,
					MUTED_COLOR, false);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private void drawLabel(GuiGraphicsExtractor graphics, String key, int y) {
		graphics.text(font, Component.translatable(key), labelX, y + 6, TEXT_COLOR, false);
	}

	private Component hintText() {
		if (config.mode == TridentAssistConfig.ReUseMode.SPAM) {
			return Component.translatable("screen.tridentassist.hint.spam");
		}

		if (!config.delayEnabled || config.repeatDelayTicks() <= 0) {
			return Component.translatable("screen.tridentassist.hint.perfect");
		}

		return Component.translatable("screen.tridentassist.hint.perfect_delay",
				config.repeatDelayTicks(),
				formatDelay(config.repeatDelayTicks() / 20.0));
	}
}
