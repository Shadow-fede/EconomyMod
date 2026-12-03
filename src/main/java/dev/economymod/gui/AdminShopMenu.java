package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.model.AdminShop;
import dev.economymod.model.AdminShopItem;
import dev.economymod.service.AdminShopService;
import dev.economymod.util.ChatInput;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * A global server shop. Players: left click buys, right click sells.
 * Admins in edit mode: click an inventory item to add it, click items to edit them.
 */
public final class AdminShopMenu extends PagedMenu<AdminShopItem> {
	private final String shopId;
	private boolean edit;
	private boolean iconMode;

	private AdminShopMenu(int id, ServerPlayer player, String shopId, boolean edit, int page) {
		super(id, player, page);
		this.shopId = shopId;
		this.edit = edit;
	}

	public static void open(ServerPlayer player, String shopId, boolean edit, int page) {
		AdminShop s = AdminShopService.get(shopId);
		if (s == null) {
			player.sendSystemMessage(Msg.err("This shop doesn't exist."));
			return;
		}
		boolean canEdit = edit && AdminShopService.canManage(player);
		BaseMenu.open(player, Component.literal(s.displayName), id -> new AdminShopMenu(id, player, shopId, canEdit, page));
	}

	private AdminShop shop() {
		return AdminShopService.get(shopId);
	}

	@Override
	protected List<AdminShopItem> entries() {
		AdminShop s = shop();
		return s == null ? List.of() : new ArrayList<>(s.items);
	}

	@Override
	protected String emptyText() {
		return edit ? "Click an item in your inventory to add it" : "Empty shop";
	}

	private static long bulkLots(AdminShopItem i) {
		return Math.max(1, i.item.getMaxStackSize() / Math.max(1, i.amount));
	}

	@Override
	protected ItemStack icon(AdminShopItem i) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Amount: " + i.amount, ChatFormatting.GRAY));
		lore.add(Icons.line("Buy: " + (i.buyPrice > 0 ? Eco.format(i.buyPrice) : "not available"),
				i.buyPrice > 0 ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
		lore.add(Icons.line("Sell: " + (i.sellPrice > 0 ? Eco.format(i.sellPrice) : "not available"),
				i.sellPrice > 0 ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY));
		lore.add(Component.empty());
		if (edit) {
			lore.add(Icons.line("Left click: edit", ChatFormatting.LIGHT_PURPLE));
			lore.add(Icons.line("Q (drop): move left", ChatFormatting.LIGHT_PURPLE));
			lore.add(Icons.line("Shift + left click: move right", ChatFormatting.LIGHT_PURPLE));
			lore.add(Icons.line("Shift + right click: remove", ChatFormatting.RED));
		} else {
			if (i.buyPrice > 0) {
				lore.add(Icons.line("Left click: buy " + i.amount, ChatFormatting.YELLOW));
				long bulk = bulkLots(i);
				if (bulk > 1) lore.add(Icons.line("Shift + left click: buy " + bulk * i.amount
						+ " (" + Eco.format(i.buyPrice * bulk) + ")", ChatFormatting.YELLOW));
			}
			if (i.sellPrice > 0) {
				int have = ItemUtil.count(player, i.item);
				lore.add(Icons.line("Right click: sell " + i.amount, ChatFormatting.YELLOW));
				lore.add(Icons.line("Shift + right click: sell all (" + have + " in your inventory)", ChatFormatting.YELLOW));
			}
		}
		return Icons.withLore(i.item, i.amount, lore);
	}

	@Override
	protected void onEntryClick(AdminShopItem i, Click click) {
		AdminShop s = shop();
		if (s == null || s.item(i.id) == null) return;
		if (edit) {
			switch (click) {
				case LEFT, RIGHT -> openEditor(s, i, i.item, i.amount, i.buyPrice, i.sellPrice);
				case DROP -> AdminShopService.moveItem(s, i, -1);
				case SHIFT_LEFT -> AdminShopService.moveItem(s, i, 1);
				case SHIFT_RIGHT -> {
					AdminShopService.removeItem(s, i);
					player.sendSystemMessage(Msg.ok("Item removed from the shop."));
				}
				default -> {
				}
			}
			return;
		}
		switch (click) {
			case LEFT -> AdminShopService.buy(player, s, i, 1);
			case SHIFT_LEFT -> AdminShopService.buy(player, s, i, bulkLots(i));
			case RIGHT -> AdminShopService.sell(player, s, i, 1);
			case SHIFT_RIGHT -> AdminShopService.sell(player, s, i, Integer.MAX_VALUE);
			default -> {
			}
		}
	}

	private void openEditor(AdminShop s, AdminShopItem existing, ItemStack item, int amount, long buy, long sell) {
		OfferEditorMenu.State st = new OfferEditorMenu.State();
		st.title = existing == null ? "New item: " + s.displayName : "Edit item";
		st.item = item.copyWithCount(1);
		st.itemSelectable = existing == null;
		st.quantity = Math.max(1, amount);
		st.maxQuantity = 2304;
		st.quantityLabel = "Amount per transaction";
		st.prices.add(new OfferEditorMenu.Price("Buy price", buy, true));
		st.prices.add(new OfferEditorMenu.Price("Sell price", sell, true));
		st.confirmLabel = existing == null ? "Add to shop" : "Save changes";
		st.onConfirm = state -> {
			AdminShop cur = shop();
			if (cur == null) return true;
			long b = state.prices.get(0).value, v = state.prices.get(1).value;
			if (b > 0 && v > b) {
				player.sendSystemMessage(Msg.err("The sell price is higher than the buy price (infinite money)."));
				return false;
			}
			if (existing == null) {
				if (AdminShopService.addItem(cur, state.item, state.quantity, b, v) == null) {
					player.sendSystemMessage(Msg.err("The shop is full."));
				} else {
					player.sendSystemMessage(Msg.ok("Added " + ItemUtil.describe(state.item, state.quantity) + " to the shop."));
				}
			} else if (cur.item(existing.id) != null) {
				existing.amount = state.quantity;
				existing.buyPrice = b;
				existing.sellPrice = v;
				AdminShopService.updateItem(existing);
				player.sendSystemMessage(Msg.ok("Item updated."));
			}
			open(player, shopId, true, page);
			return false;
		};
		st.onCancel = p -> open(p, shopId, true, page);
		OfferEditorMenu.open(player, st);
	}

	@Override
	protected void onInventoryClick(int inventorySlot, ItemStack stack, Click click) {
		AdminShop s = shop();
		if (!edit || s == null || stack.isEmpty()) return;
		if (iconMode) {
			s.icon = stack.copyWithCount(1);
			AdminShopService.update(s);
			iconMode = false;
			player.sendSystemMessage(Msg.ok("Icon updated."));
			return;
		}
		openEditor(s, null, stack, stack.getCount(), Eco.unit(), 0);
	}

	@Override
	protected void drawControls() {
		AdminShop s = shop();
		if (s == null) return;
		set(48, Icons.back(), c -> AdminShopsMenu.open(player, 0));
		set(49, Icons.of(Items.SUNFLOWER, "Balance: " + Eco.format(Eco.balance(player)), ChatFormatting.GOLD));
		if (!AdminShopService.canManage(player)) return;
		set(46, Icons.glowIf(Icons.of(Items.COMPARATOR, edit ? "Edit mode: ON" : "Edit mode", ChatFormatting.LIGHT_PURPLE,
				Icons.line("Click to " + (edit ? "go back to the customer view" : "edit the shop"), ChatFormatting.GRAY)), edit), c -> {
			edit = !edit;
			iconMode = false;
		});
		if (!edit) return;
		set(47, Icons.of(Items.NAME_TAG, "Rename", ChatFormatting.AQUA), c -> ChatInput.request(player,
				"Type the new display name:", name -> {
					AdminShop cur = shop();
					if (cur != null && !name.isBlank()) {
						cur.displayName = name.trim();
						AdminShopService.update(cur);
						player.sendSystemMessage(Msg.ok("Name updated."));
					}
					open(player, shopId, true, page);
				}, () -> open(player, shopId, true, page)));
		set(50, Icons.glowIf(Icons.of(Items.ITEM_FRAME, iconMode ? "Icon mode ON" : "Change icon", ChatFormatting.LIGHT_PURPLE,
				Icons.line("Then click an item in your inventory", ChatFormatting.GRAY)), iconMode), c -> iconMode = !iconMode);
		set(51, Icons.of(Items.BOOK, "Help", ChatFormatting.WHITE,
				Icons.line("Click an item in your inventory", ChatFormatting.GRAY),
				Icons.line("to add it with all its components", ChatFormatting.GRAY),
				Icons.line("(enchantments, name...). Price 0 =", ChatFormatting.GRAY),
				Icons.line("that operation is disabled.", ChatFormatting.GRAY)));
		set(52, Icons.of(Items.LAVA_BUCKET, "Delete shop", ChatFormatting.RED), c -> ConfirmMenu.open(player,
				new ItemStack(Items.EMERALD), "Delete shop '" + s.displayName + "' and all its items?", p -> {
					AdminShop cur = shop();
					if (cur != null) AdminShopService.delete(cur);
					p.sendSystemMessage(Msg.ok("Shop deleted."));
					AdminShopsMenu.open(p, 0);
				}, p -> open(p, shopId, true, page)));
	}
}
