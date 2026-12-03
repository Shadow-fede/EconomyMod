package dev.economymod.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/** Costruzione delle icone delle GUI. */
public final class Icons {
	private Icons() {}

	public static Component line(String text, ChatFormatting... styles) {
		MutableComponent c = Component.literal(text);
		c.withStyle(styles);
		return c.withStyle(s -> s.withItalic(false));
	}

	/** Icona semplice con nome e righe descrittive. */
	public static ItemStack of(Item item, String name, ChatFormatting color, Component... lore) {
		return of(new ItemStack(item), name, color, List.of(lore));
	}

	public static ItemStack of(ItemStack base, String name, ChatFormatting color, List<Component> lore) {
		ItemStack stack = base.copy();
		stack.set(DataComponents.CUSTOM_NAME, line(name, color));
		if (!lore.isEmpty()) stack.set(DataComponents.LORE, new ItemLore(trim(lore)));
		return stack;
	}

	/**
	 * Copia di un oggetto reale (mantiene nome, incantesimi, ecc.) con righe aggiuntive in coda alla descrizione.
	 * La quantità mostrata è limitata alla dimensione massima della pila.
	 */
	public static ItemStack withLore(ItemStack base, int displayCount, List<Component> extra) {
		ItemStack stack = base.copyWithCount(Math.clamp(displayCount, 1, Math.max(1, base.getMaxStackSize())));
		List<Component> lore = new ArrayList<>();
		ItemLore existing = stack.get(DataComponents.LORE);
		if (existing != null) lore.addAll(existing.lines());
		if (!lore.isEmpty() && !extra.isEmpty()) lore.add(Component.empty());
		lore.addAll(extra);
		stack.set(DataComponents.LORE, new ItemLore(trim(lore)));
		return stack;
	}

	private static List<Component> trim(List<Component> lore) {
		return lore.size() > ItemLore.MAX_LINES ? new ArrayList<>(lore.subList(0, ItemLore.MAX_LINES)) : lore;
	}

	public static ItemStack filler() {
		ItemStack s = new ItemStack(Items.STAINED_GLASS_PANE.gray());
		s.set(DataComponents.CUSTOM_NAME, Component.literal(" "));
		s.set(DataComponents.TOOLTIP_DISPLAY, new net.minecraft.world.item.component.TooltipDisplay(true, new java.util.LinkedHashSet<>()));
		return s;
	}

	public static ItemStack glow(ItemStack stack) {
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		return stack;
	}

	public static ItemStack glowIf(ItemStack stack, boolean glow) {
		return glow ? glow(stack) : stack;
	}

	public static ItemStack back() {
		return of(Items.ARROW, "Back", ChatFormatting.YELLOW);
	}

	public static ItemStack close() {
		return of(Items.BARRIER, "Close", ChatFormatting.RED);
	}
}
