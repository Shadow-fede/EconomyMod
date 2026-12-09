package dev.economymod.util;

import dev.economymod.config.ModConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Operations on the player's main inventory (36 slots: hotbar + backpack). */
public final class ItemUtil {
	private ItemUtil() {}

	public static final int MAIN_SLOTS = Inventory.INVENTORY_SIZE;

	public static boolean same(ItemStack a, ItemStack b) {
		return ItemStack.isSameItemSameComponents(a, b);
	}

	/** How many identical items (same type and components) the player has. */
	public static int count(ServerPlayer player, ItemStack template) {
		Inventory inv = player.getInventory();
		int n = 0;
		for (int i = 0; i < MAIN_SLOTS; i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && same(s, template)) n += s.getCount();
		}
		return n;
	}

	/** Removes up to {@code amount} identical items; returns how many were removed. */
	public static int remove(ServerPlayer player, ItemStack template, int amount) {
		Inventory inv = player.getInventory();
		int left = amount;
		for (int i = 0; i < MAIN_SLOTS && left > 0; i++) {
			ItemStack s = inv.getItem(i);
			if (s.isEmpty() || !same(s, template)) continue;
			int take = Math.min(left, s.getCount());
			s.shrink(take);
			if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
			left -= take;
		}
		inv.setChanged();
		return amount - left;
	}

	/** How many identical items fit in the inventory. */
	public static int space(ServerPlayer player, ItemStack template) {
		Inventory inv = player.getInventory();
		int max = template.getMaxStackSize();
		int n = 0;
		for (int i = 0; i < MAIN_SLOTS; i++) {
			ItemStack s = inv.getItem(i);
			if (s.isEmpty()) n += max;
			else if (same(s, template)) n += Math.max(0, max - s.getCount());
		}
		return n;
	}

	/** Gives {@code amount} copies of the item; returns how many did NOT fit in the inventory. */
	public static int give(ServerPlayer player, ItemStack template, long amount) {
		Inventory inv = player.getInventory();
		int max = Math.max(1, template.getMaxStackSize());
		long left = amount;
		while (left > 0) {
			int n = (int) Math.min(left, max);
			ItemStack stack = template.copyWithCount(n);
			inv.add(stack);
			int added = n - stack.getCount();
			left -= added;
			if (added < n) break; // inventory full
		}
		inv.setChanged();
		return (int) Math.min(Integer.MAX_VALUE, left);
	}

	public static String id(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	public static boolean blacklisted(ItemStack stack) {
		return ModConfig.get().blacklistedItems.contains(id(stack));
	}

	/** Readable name, e.g. "Diamond" or the custom name. */
	public static String name(ItemStack stack) {
		return stack.getHoverName().getString();
	}

	public static String describe(ItemStack stack, long quantity) {
		return quantity + "x " + name(stack);
	}
}
