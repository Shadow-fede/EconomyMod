package dev.economymod.gui;

import dev.economymod.model.AdminShop;
import dev.economymod.service.AdminShopService;
import dev.economymod.util.ChatInput;
import dev.economymod.util.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** List of global server shops (categories). */
public final class AdminShopsMenu extends PagedMenu<AdminShop> {
	private AdminShopsMenu(int id, ServerPlayer player, int page) {
		super(id, player, page);
	}

	public static void open(ServerPlayer player, int page) {
		BaseMenu.open(player, Component.literal("Server shop"), id -> new AdminShopsMenu(id, player, page));
	}

	@Override
	protected List<AdminShop> entries() {
		return AdminShopService.all();
	}

	@Override
	protected String emptyText() {
		return "No server shops";
	}

	@Override
	protected ItemStack icon(AdminShop s) {
		List<Component> lore = new ArrayList<>();
		lore.add(Icons.line(s.items.size() + " items", ChatFormatting.GRAY));
		lore.add(Component.empty());
		lore.add(Icons.line("Click to open", ChatFormatting.YELLOW));
		if (AdminShopService.canManage(player)) {
			lore.add(Icons.line("Shift + right click: edit", ChatFormatting.LIGHT_PURPLE));
			lore.add(Icons.line("Q (drop): move left", ChatFormatting.LIGHT_PURPLE));
			lore.add(Icons.line("Id: " + s.id, ChatFormatting.DARK_GRAY));
		}
		ItemStack base = s.icon != null ? s.icon : new ItemStack(Items.EMERALD);
		return Icons.of(base.copyWithCount(1), s.displayName, ChatFormatting.GREEN, lore);
	}

	@Override
	protected void onEntryClick(AdminShop s, Click click) {
		boolean admin = AdminShopService.canManage(player);
		if (admin && click == Click.SHIFT_RIGHT) AdminShopMenu.open(player, s.id, true, 0);
		else if (admin && click == Click.DROP) AdminShopService.move(s, -1);
		else AdminShopMenu.open(player, s.id, false, 0);
	}

	@Override
	protected void drawControls() {
		set(48, Icons.back(), c -> MarketMenu.open(player));
		if (AdminShopService.canManage(player)) {
			set(50, Icons.of(Items.EMERALD_BLOCK, "Create server shop", ChatFormatting.GREEN,
					Icons.line("Type in chat: <id> <display name>", ChatFormatting.GRAY),
					Icons.line("e.g. ores Ores and gems", ChatFormatting.DARK_GRAY)), c -> ChatInput.request(player,
					"Type the id (no spaces) and the shop name, e.g. 'ores Ores and gems':", text -> {
						String[] parts = text.trim().split("\\s+", 2);
						AdminShop s = AdminShopService.create(parts[0], parts.length > 1 ? parts[1] : parts[0]);
						if (s == null) {
							player.sendSystemMessage(Msg.err("Invalid or already used id (use a-z, 0-9, _ or -)."));
							open(player, page);
						} else {
							player.sendSystemMessage(Msg.ok("Shop '" + s.displayName + "' created. Click items in your inventory to add them."));
							AdminShopMenu.open(player, s.id, true, 0);
						}
					}, () -> open(player, page)));
		}
	}
}
