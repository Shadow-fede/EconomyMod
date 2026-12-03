package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.model.PlayerShop;
import dev.economymod.model.ShopListing;
import dev.economymod.service.ShopService;
import dev.economymod.util.ChatInput;
import dev.economymod.util.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Storefront of a player shop, as seen by customers. */
public final class ShopViewMenu extends PagedMenu<ShopListing> {
	private final long shopId;

	private ShopViewMenu(int id, ServerPlayer player, long shopId, int page) {
		super(id, player, page);
		this.shopId = shopId;
	}

	public static void open(ServerPlayer player, long shopId, int page) {
		PlayerShop s = ShopService.get(shopId);
		if (s == null) {
			player.sendSystemMessage(Msg.err("This shop no longer exists."));
			return;
		}
		BaseMenu.open(player, Component.literal(s.name + " - " + s.ownerName), id -> new ShopViewMenu(id, player, shopId, page));
	}

	private PlayerShop shop() {
		return ShopService.get(shopId);
	}

	@Override
	protected List<ShopListing> entries() {
		PlayerShop s = shop();
		return s == null ? List.of() : new ArrayList<>(s.listings);
	}

	@Override
	protected String emptyText() {
		return "This shop isn't selling anything yet";
	}

	@Override
	protected ItemStack icon(ShopListing l) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line("Price: " + Eco.format(l.price) + " for " + l.amount, ChatFormatting.GOLD));
		lore.add(Icons.line("In stock: " + l.stock + " (" + l.lots() + (l.lots() == 1 ? " lot)" : " lots)"),
				l.lots() > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
		lore.add(Component.empty());
		if (l.lots() > 0) {
			lore.add(Icons.line("Left click: buy 1 lot", ChatFormatting.YELLOW));
			lore.add(Icons.line("Shift + left click: buy " + bulkLots(l) + " lots", ChatFormatting.YELLOW));
			lore.add(Icons.line("Right click: choose how many lots", ChatFormatting.YELLOW));
		} else {
			lore.add(Icons.line("OUT OF STOCK", ChatFormatting.RED, ChatFormatting.BOLD));
		}
		return Icons.withLore(l.item, l.amount, lore);
	}

	/** Lots bought with Shift: about one stack of items. */
	private static long bulkLots(ShopListing l) {
		long perStack = Math.max(1, l.item.getMaxStackSize() / Math.max(1, l.amount));
		return Math.max(1, Math.min(perStack, l.lots()));
	}

	@Override
	protected void onEntryClick(ShopListing l, Click click) {
		PlayerShop s = shop();
		if (s == null) {
			player.closeContainer();
			return;
		}
		switch (click) {
			case LEFT -> ShopService.buy(player, s, l, 1);
			case SHIFT_LEFT -> ShopService.buy(player, s, l, bulkLots(l));
			case RIGHT, SHIFT_RIGHT -> {
				if (l.lots() <= 0) return;
				ChatInput.request(player, "How many lots of " + l.amount + "x " + l.item.getHoverName().getString()
						+ " do you want to buy? (max " + l.lots() + ", " + Eco.format(l.price) + " each)", text -> {
					try {
						long n = Long.parseLong(text.trim());
						if (n > 0) ShopService.buy(player, s, l, n);
						else player.sendSystemMessage(Msg.err("Invalid number."));
					} catch (NumberFormatException e) {
						player.sendSystemMessage(Msg.err("Invalid number."));
					}
					open(player, shopId, page);
				}, () -> open(player, shopId, page));
			}
			default -> {
			}
		}
	}

	@Override
	protected void drawControls() {
		PlayerShop s = shop();
		set(48, Icons.back(), c -> PlayerShopsMenu.open(player, null, 0));
		set(49, Icons.of(Items.SUNFLOWER, "Balance: " + Eco.format(Eco.balance(player)), ChatFormatting.GOLD));
		if (s != null) {
			set(50, Icons.of(Items.PLAYER_HEAD, "Owner: " + s.ownerName, ChatFormatting.AQUA,
					Icons.line("Other shops by " + s.ownerName, ChatFormatting.YELLOW)), c -> PlayerShopsMenu.open(player, s.ownerName, 0));
			if (ShopService.canManage(player, s)) {
				set(52, Icons.of(Items.WRITABLE_BOOK, "Manage shop", ChatFormatting.LIGHT_PURPLE), c -> ShopManageMenu.open(player, shopId, 0));
			}
		}
	}
}
