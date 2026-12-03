package dev.economymod.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.function.Consumer;

/** Richiesta di conferma per le azioni irreversibili. */
public final class ConfirmMenu extends BaseMenu {
	private final ItemStack subject;
	private final String question;
	private final Consumer<ServerPlayer> onYes;
	private final Consumer<ServerPlayer> onNo;

	private ConfirmMenu(int id, ServerPlayer player, ItemStack subject, String question, Consumer<ServerPlayer> onYes, Consumer<ServerPlayer> onNo) {
		super(id, player, 3);
		this.subject = subject;
		this.question = question;
		this.onYes = onYes;
		this.onNo = onNo;
	}

	public static void open(ServerPlayer player, ItemStack subject, String question, Consumer<ServerPlayer> onYes, Consumer<ServerPlayer> onNo) {
		BaseMenu.open(player, Component.literal("Confirm"), id -> new ConfirmMenu(id, player, subject, question, onYes, onNo));
	}

	@Override
	protected void draw() {
		set(13, Icons.of(subject.isEmpty() ? new ItemStack(Items.PAPER) : subject, question, ChatFormatting.YELLOW, java.util.List.of()));
		set(11, Icons.of(Items.EMERALD_BLOCK, "Confirm", ChatFormatting.GREEN), c -> {
			player.closeContainer();
			onYes.accept(player);
		});
		set(15, Icons.of(Items.REDSTONE_BLOCK, "Cancel", ChatFormatting.RED), c -> {
			player.closeContainer();
			if (onNo != null) onNo.accept(player);
		});
		fill(0, 27);
	}
}
