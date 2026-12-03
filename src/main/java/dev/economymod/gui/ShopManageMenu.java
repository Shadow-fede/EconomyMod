package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.model.PlayerShop;
import dev.economymod.model.ShopListing;
import dev.economymod.service.ShopService;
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
 * Shop management (owner or moderator).
 * Clicking an inventory item = new listing (or new icon, in icon mode). The listing starts with empty stock:
 * stock is added afterwards with a left click on the listing.
 */
public final class ShopManageMenu extends PagedMenu<ShopListing> {
	private final long shopId;
	private boolean iconMode;

	private ShopManageMenu(int id, ServerPlayer player, long shopId, int page) {
		super(id, player, page);
		this.shopId = shopId;
	}

	public static void open(ServerPlayer player, long shopId, int page) {
		PlayerShop s = ShopService.get(shopId);
		if (s == null) {
			player.sendSystemMessage(Msg.err("This shop no longer exists."));
			return;
		}
		if (!ShopService.canManage(player, s)) {
			player.sendSystemMessage(Msg.err("You can't manage this shop."));
			return;
		}
		BaseMenu.open(player, Component.literal("Manage: " + s.name), id -> new ShopManageMenu(id, player, shopId, page));
	}

	private PlayerShop shop() {
		return ShopService.get(shopId);
	}

	private boolean isOwner(PlayerShop s) {
		return s.owner.equals(player.getUUID());
	}

	@Override
	protected List<ShopListing> entries() {
		PlayerShop s = shop();
		return s == null ? List.of() : new ArrayList<>(s.listings);
	}

	@Override
	protected String emptyText() {
		return "Click an item in your inventory to put it up for sale";
	}

	@Override
	protected ItemStack icon(ShopListing l) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Price: " + Eco.format(l.price) + " for " + l.amount, ChatFormatting.GOLD));
		lore.add(Icons.line("Stock: " + l.stock + " (" + l.lots() + " lots)", l.lots() > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
		lore.add(Component.empty());
		if (isOwner(shop())) {
			lore.add(Icons.line("Left click: add stock from your inventory", ChatFormatting.YELLOW));
			lore.add(Icons.line("Right click: take out one stack", ChatFormatting.YELLOW));
		}
		lore.add(Icons.line("Shift + left click: edit price/amount", ChatFormatting.AQUA));
		lore.add(Icons.line("Q (drop): move left", ChatFormatting.AQUA));
		lore.add(Icons.line("Shift + right click: remove listing", ChatFormatting.RED));
		return Icons.withLore(l.item, l.amount, lore);
	}

	@Override
	protected void onEntryClick(ShopListing l, Click click) {
		PlayerShop s = shop();
		if (s == null || s.listing(l.id) == null) return;
		switch (click) {
			case LEFT -> {
				if (isOwner(s)) ShopService.restock(player, l);
			}
			case RIGHT -> {
				if (isOwner(s)) ShopService.unstock(player, l, l.item.getMaxStackSize());
			}
			case SHIFT_LEFT -> openEditor(s, l, l.item, l.amount, l.price);
			case DROP -> ShopService.moveListing(s, l, -1);
			case SHIFT_RIGHT -> ConfirmMenu.open(player, l.item.copyWithCount(1),
					"Remove this listing?" + (l.stock > 0 ? " The " + l.stock + " items in stock will be returned." : ""),
					p -> {
						PlayerShop cur = shop();
						if (cur != null && cur.listing(l.id) != null) ShopService.removeListing(p, cur, l);
						open(p, shopId, page);
					}, p -> open(p, shopId, page));
			default -> {
			}
		}
	}

	/** Editor for a new listing ({@code existing} = null) or to edit one. */
	private void openEditor(PlayerShop s, ShopListing existing, ItemStack item, int amount, long price) {
		OfferEditorMenu.State st = new OfferEditorMenu.State();
		st.title = existing == null ? "New listing" : "Edit listing";
		st.item = item.copyWithCount(1);
		st.itemSelectable = existing == null;
		st.quantity = Math.max(1, amount);
		st.maxQuantity = 2304;
		st.quantityLabel = "Items per lot";
		st.prices.add(new OfferEditorMenu.Price("Price per lot", price, false));
		st.confirmLabel = existing == null ? "Create listing" : "Save changes";
		st.onConfirm = state -> {
			PlayerShop cur = shop();
			if (cur == null) return true;
			long p = state.prices.getFirst().value;
			if (existing == null) {
				// No items are moved here: stock is added afterwards from the management GUI
				ShopService.addListing(player, cur, state.item, state.quantity, p);
			} else if (cur.listing(existing.id) != null) {
				ShopService.editListing(existing, state.quantity, p);
				player.sendSystemMessage(Msg.ok("Listing updated."));
			}
			open(player, shopId, page);
			return false;
		};
		st.onCancel = p -> open(p, shopId, page);
		OfferEditorMenu.open(player, st);
	}

	@Override
	protected void onInventoryClick(int inventorySlot, ItemStack stack, Click click) {
		PlayerShop s = shop();
		if (s == null || stack.isEmpty()) return;
		if (iconMode) {
			ShopService.setIcon(s, stack);
			iconMode = false;
			player.sendSystemMessage(Msg.ok("Shop icon updated."));
			return;
		}
		if (ItemUtil.blacklisted(stack)) {
			player.sendSystemMessage(Msg.err("This item can't be sold."));
			return;
		}
		for (ShopListing l : s.listings) {
			if (ItemUtil.same(l.item, stack)) {
				player.sendSystemMessage(Msg.info("You already have a listing for this item: left-click it to add stock."));
				break;
			}
		}
		openEditor(s, null, stack, stack.getCount(), Eco.unit());
	}

	@Override
	protected void drawControls() {
		PlayerShop s = shop();
		if (s == null) return;
		set(46, Icons.glowIf(Icons.of(Items.ITEM_FRAME, iconMode ? "Icon mode ON" : "Change icon", ChatFormatting.LIGHT_PURPLE,
				Icons.line(iconMode ? "Click an item in your inventory" : "Then click an item in your inventory", ChatFormatting.GRAY)), iconMode),
				c -> iconMode = !iconMode);
		set(47, Icons.of(Items.NAME_TAG, "Rename", ChatFormatting.AQUA), c -> ChatInput.request(player,
				"Type the new shop name:", name -> {
					PlayerShop cur = shop();
					if (cur != null) ShopService.rename(player, cur, name);
					open(player, shopId, page);
				}, () -> open(player, shopId, page)));
		set(48, Icons.back(), c -> {
			if (isOwner(s)) MyShopsMenu.open(player);
			else PlayerShopsMenu.open(player, null, 0);
		});
		int limit = isOwner(s) ? ShopService.listingLimit(player) : ShopService.LISTINGS_CAP;
		set(49, Icons.of(Items.BOOK, s.name, ChatFormatting.GOLD,
				Icons.line("Owner: " + s.ownerName, ChatFormatting.GRAY),
				Icons.line("Listings: " + s.listings.size() + "/" + limit, ChatFormatting.GRAY),
				Component.empty(),
				Icons.line("Click an item in your inventory", ChatFormatting.YELLOW),
				Icons.line("to create a new listing,", ChatFormatting.YELLOW),
				Icons.line("then left-click it to add stock", ChatFormatting.YELLOW)));
		set(50, Icons.of(Items.SPYGLASS, "View as customer", ChatFormatting.AQUA), c -> ShopViewMenu.open(player, shopId, 0));
		set(52, Icons.of(Items.LAVA_BUCKET, "Delete shop", ChatFormatting.RED,
				Icons.line("The stock will be returned", ChatFormatting.GRAY)), c -> ConfirmMenu.open(player, new ItemStack(Items.CHEST),
				"Permanently delete shop '" + s.name + "'?", p -> {
					PlayerShop cur = shop();
					if (cur != null) ShopService.delete(p, cur);
					if (isOwner(s)) MyShopsMenu.open(p);
				}, p -> open(p, shopId, page)));
	}
}
