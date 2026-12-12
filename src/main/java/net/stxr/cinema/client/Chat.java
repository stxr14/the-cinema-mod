package net.stxr.cinema.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

/** Chat lines from the mod: a small "Cinema" tag, then the message. Safe from any thread. */
public final class Chat {
	public static final int ACCENT = 0xF5B841; // marquee gold
	public static final int RED = 0xFF6B6B;

	private Chat() {}

	public static MutableComponent tag() {
		return Component.literal("🎬 Cinema ").withStyle(s -> s.withColor(TextColor.fromRgb(ACCENT)).withBold(true))
				.append(Component.literal("» ").withStyle(s -> s.withColor(ChatFormatting.DARK_GRAY).withBold(false)));
	}

	public static void say(Component text) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player != null) mc.player.sendSystemMessage(tag().append(text));
		});
	}

	public static void say(String text) {
		say(Component.literal(text).withStyle(ChatFormatting.WHITE));
	}

	public static void error(String text) {
		say(Component.literal(text).withStyle(s -> s.withColor(TextColor.fromRgb(RED))));
	}

	public static MutableComponent button(String label, String command, String hover) {
		return Component.literal("[" + label + "]").withStyle(s -> s.withColor(TextColor.fromRgb(ACCENT)).withUnderlined(true)
				.withClickEvent(new ClickEvent.RunCommand(command)).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
	}

	/** A command the player can click to put in the chat box (to finish typing it). */
	public static MutableComponent suggest(String label, String command, String hover) {
		return Component.literal(label).withStyle(s -> s.withColor(TextColor.fromRgb(ACCENT))
				.withClickEvent(new ClickEvent.SuggestCommand(command)).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
	}

	public static MutableComponent text(String s) {
		return Component.literal(s).withStyle(ChatFormatting.WHITE);
	}

	public static MutableComponent gray(String s) {
		return Component.literal(s).withStyle(ChatFormatting.GRAY);
	}
}
