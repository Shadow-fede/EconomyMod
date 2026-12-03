package dev.economymod.gui;

import dev.economymod.EconomyMod;
import dev.economymod.util.Msg;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import java.util.function.IntFunction;

/**
 * Base delle GUI lato server: un baule i cui oggetti sono pulsanti. Funziona con client vanilla.
 * Nessun oggetto può essere preso o spostato; i clic sull'inventario del giocatore vengono passati a
 * {@link #onInventoryClick} (per selezionare un oggetto da vendere).
 */
public abstract class BaseMenu extends ChestMenu {
	public enum Click {
		LEFT, RIGHT, SHIFT_LEFT, SHIFT_RIGHT, DROP, OTHER;

		public boolean shift() {
			return this == SHIFT_LEFT || this == SHIFT_RIGHT;
		}

		public boolean left() {
			return this == LEFT || this == SHIFT_LEFT;
		}

		public boolean right() {
			return this == RIGHT || this == SHIFT_RIGHT;
		}
	}

	@FunctionalInterface
	public interface Action {
		void run(Click click);
	}

	protected final ServerPlayer player;
	private final Container box;
	private final Action[] actions;
	private int ticks;

	protected BaseMenu(int syncId, ServerPlayer player, int rows) {
		super(type(rows), syncId, player.getInventory(), new SimpleContainer(rows * 9), rows);
		this.player = player;
		this.box = getContainer();
		this.actions = new Action[rows * 9];
	}

	private static MenuType<?> type(int rows) {
		return switch (rows) {
			case 1 -> MenuType.GENERIC_9x1;
			case 2 -> MenuType.GENERIC_9x2;
			case 3 -> MenuType.GENERIC_9x3;
			case 4 -> MenuType.GENERIC_9x4;
			case 5 -> MenuType.GENERIC_9x5;
			default -> MenuType.GENERIC_9x6;
		};
	}

	/** Apre una GUI: il menu viene creato e disegnato dalla factory. */
	public static void open(ServerPlayer player, Component title, IntFunction<? extends BaseMenu> factory) {
		player.openMenu(new SimpleMenuProvider((id, inv, p) -> {
			BaseMenu m = factory.apply(id);
			m.redraw();
			return m;
		}, title));
	}

	protected int size() {
		return actions.length;
	}

	/** Disegna i pulsanti (chiamato dopo ogni azione). */
	protected abstract void draw();

	public final void redraw() {
		for (int i = 0; i < actions.length; i++) {
			actions[i] = null;
			box.setItem(i, ItemStack.EMPTY);
		}
		draw();
	}

	protected void set(int slot, ItemStack icon, Action action) {
		if (slot < 0 || slot >= actions.length) return;
		box.setItem(slot, icon);
		actions[slot] = action;
	}

	protected void set(int slot, ItemStack icon) {
		set(slot, icon, null);
	}

	/** Riempie con pannelli grigi gli slot vuoti nell'intervallo [from, to). */
	protected void fill(int from, int to) {
		for (int i = from; i < to && i < actions.length; i++) {
			if (box.getItem(i).isEmpty()) box.setItem(i, Icons.filler());
		}
	}

	/** Clic su uno slot dell'inventario del giocatore (indice 0-35 dell'inventario). */
	protected void onInventoryClick(int inventorySlot, ItemStack stack, Click click) {
	}

	/** Chiamato una volta al secondo mentre la GUI è aperta (per i timer). */
	protected void onSecond() {
	}

	private static Click map(ContainerInput input, int button) {
		if (input == ContainerInput.PICKUP) return button == 0 ? Click.LEFT : button == 1 ? Click.RIGHT : Click.OTHER;
		if (input == ContainerInput.QUICK_MOVE) return button == 0 ? Click.SHIFT_LEFT : Click.SHIFT_RIGHT;
		if (input == ContainerInput.THROW) return Click.DROP;
		return Click.OTHER;
	}

	@Override
	public void clicked(int slot, int button, ContainerInput input, Player p) {
		Click click = map(input, button);
		if (click != Click.OTHER) {
			try {
				if (slot >= 0 && slot < actions.length) {
					Action a = actions[slot];
					if (a != null) {
						a.run(click);
						if (player.containerMenu == this) redraw();
					}
				} else if (slot >= actions.length && slot < slots.size()) {
					int k = slot - actions.length;
					int invSlot = k < 27 ? k + 9 : k - 27; // prima lo zaino (9-35), poi la hotbar (0-8)
					onInventoryClick(invSlot, player.getInventory().getItem(invSlot), click);
					if (player.containerMenu == this) redraw();
				}
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Error in GUI {}", getClass().getSimpleName(), e);
				player.sendSystemMessage(Msg.err("An error occurred, operation cancelled."));
				player.closeContainer();
				return;
			}
		}
		if (player.containerMenu == this) sendAllDataToRemote();
	}

	@Override
	public void broadcastChanges() {
		if (++ticks % 20 == 0) {
			try {
				onSecond();
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Error while updating the GUI", e);
			}
		}
		super.broadcastChanges();
	}

	@Override
	public ItemStack quickMoveStack(Player p, int index) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean stillValid(Player p) {
		return !player.isRemoved();
	}
}
