package dev.economymod.gui;

import dev.economymod.model.CollectionEntry;
import dev.economymod.service.Mailbox;
import dev.economymod.util.Msg;
import dev.economymod.util.TimeUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** Oggetti da ritirare: clic per prenderli (quanti ne entrano nell'inventario). */
public final class CollectionMenu extends PagedMenu<CollectionEntry> {
	private List<CollectionEntry> cache;

	private CollectionMenu(int id, ServerPlayer player, int page) {
		super(id, player, page);
	}

	public static void open(ServerPlayer player, int page) {
		BaseMenu.open(player, Component.literal("Collection box"), id -> new CollectionMenu(id, player, page));
	}

	@Override
	protected List<CollectionEntry> entries() {
		cache = Mailbox.entries(player.getUUID()).stream().filter(e -> !e.item.isEmpty()).toList();
		return cache;
	}

	@Override
	protected String emptyText() {
		return "Nothing to collect";
	}

	@Override
	protected ItemStack icon(CollectionEntry e) {
		return Icons.withLore(e.item, e.count, List.of(
				Icons.line("Quantity: " + e.count, ChatFormatting.GRAY),
				Icons.line(e.source, ChatFormatting.DARK_AQUA),
				Icons.line(TimeUtil.date(e.created), ChatFormatting.DARK_GRAY),
				Component.empty(),
				Icons.line("Click to collect", ChatFormatting.YELLOW)));
	}

	@Override
	protected void onEntryClick(CollectionEntry e, Click click) {
		int given = Mailbox.claim(player, e);
		if (given == 0) player.sendSystemMessage(Msg.err("Your inventory is full."));
		else player.sendSystemMessage(Msg.ok("Collected " + given + "x " + e.item.getHoverName().getString()
				+ (e.count > 0 ? " (" + e.count + " left)" : "") + "."));
	}

	@Override
	protected void drawControls() {
		set(48, Icons.back(), c -> MarketMenu.open(player));
		if (cache != null && !cache.isEmpty()) {
			set(50, Icons.of(Items.HOPPER, "Collect all", ChatFormatting.GREEN), c -> {
				int total = 0;
				boolean full = false;
				for (CollectionEntry e : Mailbox.entries(player.getUUID())) {
					total += Mailbox.claim(player, e);
					if (e.count > 0) {
						full = true;
						break;
					}
				}
				if (total > 0) player.sendSystemMessage(Msg.ok("Collected " + total + " items."));
				if (full) player.sendSystemMessage(Msg.err("Inventory full: some items are still waiting to be collected."));
			});
		}
	}
}
