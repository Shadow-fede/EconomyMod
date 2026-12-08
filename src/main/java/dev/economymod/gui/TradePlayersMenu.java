package dev.economymod.gui;

import dev.economymod.service.TradeService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.Comparator;
import java.util.List;

/** Online player picker: click a head to send a trade request. */
public final class TradePlayersMenu extends PagedMenu<ServerPlayer> {
	private TradePlayersMenu(int id, ServerPlayer player, int page) {
		super(id, player, page);
	}

	public static void open(ServerPlayer player, int page) {
		BaseMenu.open(player, Component.literal("Trade with a player"), id -> new TradePlayersMenu(id, player, page));
	}

	@Override
	protected List<ServerPlayer> entries() {
		return player.level().getServer().getPlayerList().getPlayers().stream()
				.filter(p -> !p.getUUID().equals(player.getUUID()) && !p.isSpectator())
				.sorted(Comparator.comparing(ServerPlayer::getPlainTextName, String.CASE_INSENSITIVE_ORDER))
				.toList();
	}

	@Override
	protected String emptyText() {
		return "No other players online";
	}

	@Override
	protected ItemStack icon(ServerPlayer p) {
		ItemStack head = new ItemStack(Items.PLAYER_HEAD);
		head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(p.getGameProfile()));
		boolean busy = TradeService.session(p) != null;
		return Icons.of(head, p.getPlainTextName(), ChatFormatting.AQUA, List.of(
				busy ? Icons.line("Already trading", ChatFormatting.RED) : Icons.line("Click to send a trade request", ChatFormatting.YELLOW)));
	}

	@Override
	protected void onEntryClick(ServerPlayer target, Click click) {
		player.closeContainer();
		if (target.hasDisconnected()) return;
		TradeService.request(player, target);
	}

	@Override
	protected void drawControls() {
		set(49, Icons.back(), c -> MarketMenu.open(player));
	}
}
