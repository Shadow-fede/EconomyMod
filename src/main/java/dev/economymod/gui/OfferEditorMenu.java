package dev.economymod.gui;

import dev.economymod.economy.Eco;
import dev.economymod.util.ChatInput;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.TimeUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Generic offer editor: item, quantity, one or two prices and (optionally) a duration.
 * The state lives in {@link State}, so the editor can be closed to type a value in chat and reopened.
 *
 * <pre>
 * row 0: item (slot 4)
 * row 1: quantity  [-64][-10][-1] value [+1][+10][+64]
 * row 2: price 1   [-100][-10][-1] value [+1][+10][+100]  (Shift = x100)
 * row 3: price 2 or duration
 * row 5: cancel (45) - summary (49) - confirm (53)
 * </pre>
 */
public final class OfferEditorMenu extends BaseMenu {

	public static final class Price {
		public final String label;
		public long value;
		/** If true, 0 is allowed and means "disabled". */
		public final boolean allowZero;

		public Price(String label, long value, boolean allowZero) {
			this.label = label;
			this.value = value;
			this.allowZero = allowZero;
		}
	}

	public static final class State {
		public String title = "Offer";
		public ItemStack item = ItemStack.EMPTY;
		/** If true the item is chosen by clicking in the inventory. */
		public boolean itemSelectable = true;
		/** If true the maximum quantity is what the player has in their inventory. */
		public boolean quantityFromInventory = false;
		public String quantityLabel = "Amount per lot";
		public int quantity = 1;
		public int maxQuantity = 2304;
		public final List<Price> prices = new ArrayList<>();
		/** Durations in minutes (null = no duration). */
		public List<Integer> durations;
		public int durationIndex;
		public String confirmLabel = "Confirm";
		/** Returns true if the editor can close. */
		public java.util.function.Predicate<State> onConfirm;
		public Consumer<ServerPlayer> onCancel;

		public long durationMinutes() {
			return durations == null || durations.isEmpty() ? 0 : durations.get(Math.clamp(durationIndex, 0, durations.size() - 1));
		}
	}

	private final State state;

	private OfferEditorMenu(int id, ServerPlayer player, State state) {
		super(id, player, 6);
		this.state = state;
	}

	public static void open(ServerPlayer player, State state) {
		BaseMenu.open(player, Component.literal(state.title), id -> new OfferEditorMenu(id, player, state));
	}

	private int effectiveMax() {
		int max = state.maxQuantity;
		if (state.quantityFromInventory && !state.item.isEmpty()) max = Math.min(max, ItemUtil.count(player, state.item));
		return Math.max(1, max);
	}

	@Override
	protected void draw() {
		// --- Item ---
		if (state.item.isEmpty()) {
			set(4, Icons.of(Items.ITEM_FRAME, "Select an item", ChatFormatting.YELLOW,
					Icons.line("Click an item in your inventory", ChatFormatting.GRAY)));
		} else {
			List<Component> lore = new ArrayList<>();
			lore.add(Icons.line("Quantity: " + state.quantity, ChatFormatting.GRAY));
			if (state.quantityFromInventory) lore.add(Icons.line("In your inventory: " + ItemUtil.count(player, state.item), ChatFormatting.DARK_GRAY));
			if (state.itemSelectable) lore.add(Icons.line("Click another inventory item to change it", ChatFormatting.DARK_GRAY));
			set(4, Icons.withLore(state.item, state.quantity, lore));
		}

		// --- Quantity ---
		int[] qSteps = {-64, -10, -1, 0, 1, 10, 64};
		for (int i = 0; i < 7; i++) {
			int step = qSteps[i];
			int slot = 10 + i;
			if (step == 0) {
				set(slot, Icons.of(Items.CHEST, state.quantityLabel + ": " + state.quantity, ChatFormatting.AQUA,
						Icons.line("Maximum: " + effectiveMax(), ChatFormatting.GRAY),
						Icons.line("Click: type the value in chat", ChatFormatting.YELLOW)), c -> askQuantity());
			} else {
				set(slot, stepIcon(step > 0, (step > 0 ? "+" : "") + step, null), c -> {
					state.quantity = Math.clamp((long) state.quantity + step, 1, effectiveMax());
				});
			}
		}

		// --- Prices ---
		int row = 2;
		for (Price price : state.prices) {
			drawPriceRow(row * 9, price);
			row++;
		}

		// --- Duration ---
		if (state.durations != null && !state.durations.isEmpty() && row <= 4) {
			int base = row * 9;
			set(base + 3, stepIcon(false, "Shorter", null), c -> {
				if (state.durationIndex > 0) state.durationIndex--;
			});
			set(base + 4, Icons.of(Items.CLOCK, "Duration: " + TimeUtil.formatMinutes(state.durationMinutes()), ChatFormatting.AQUA,
					Icons.line("Use the arrows to change it", ChatFormatting.GRAY)));
			set(base + 5, stepIcon(true, "Longer", null), c -> {
				if (state.durationIndex < state.durations.size() - 1) state.durationIndex++;
			});
		}

		// --- Controls ---
		set(45, Icons.of(Items.BARRIER, "Cancel", ChatFormatting.RED), c -> {
			player.closeContainer();
			if (state.onCancel != null) state.onCancel.accept(player);
		});
		List<Component> summary = new ArrayList<>();
		summary.add(Icons.line("Item: " + (state.item.isEmpty() ? "-" : ItemUtil.name(state.item)), ChatFormatting.GRAY));
		summary.add(Icons.line(state.quantityLabel + ": " + state.quantity, ChatFormatting.GRAY));
		for (Price p : state.prices) summary.add(Icons.line(p.label + ": " + priceText(p), ChatFormatting.GRAY));
		if (state.durations != null) summary.add(Icons.line("Duration: " + TimeUtil.formatMinutes(state.durationMinutes()), ChatFormatting.GRAY));
		set(49, Icons.of(Items.PAPER, "Summary", ChatFormatting.WHITE, summary.toArray(Component[]::new)));
		boolean ready = !state.item.isEmpty() && state.prices.stream().allMatch(p -> p.allowZero || p.value > 0)
				&& (state.prices.isEmpty() || state.prices.stream().anyMatch(p -> p.value > 0));
		set(53, Icons.of(ready ? Items.EMERALD_BLOCK : Items.STAINED_GLASS_PANE.red(), state.confirmLabel,
				ready ? ChatFormatting.GREEN : ChatFormatting.RED,
				Icons.line(ready ? "Click to confirm" : "Fill in the missing fields", ChatFormatting.GRAY)), c -> {
			if (!ready) return;
			if (state.quantityFromInventory && ItemUtil.count(player, state.item) < state.quantity) {
				player.sendSystemMessage(Msg.err("You no longer have enough identical items."));
				return;
			}
			if (state.onConfirm.test(state) && player.containerMenu == this) player.closeContainer();
		});
		fill(0, 54);
	}

	private void drawPriceRow(int base, Price price) {
		long unit = Eco.unit();
		long[] steps = {-100, -10, -1, 0, 1, 10, 100};
		for (int i = 0; i < 7; i++) {
			long step = steps[i];
			int slot = base + 1 + i;
			if (step == 0) {
				set(slot, Icons.of(Items.GOLD_INGOT, price.label + ": " + priceText(price), ChatFormatting.GOLD,
						Icons.line(price.allowZero ? "0 = disabled" : "Must be greater than 0", ChatFormatting.GRAY),
						Icons.line("Click: type the exact amount in chat", ChatFormatting.YELLOW)), c -> askPrice(price));
			} else {
				String label = (step > 0 ? "+" : "") + Eco.format(step * unit);
				set(slot, stepIcon(step > 0, label, "Shift: x100 (" + (step > 0 ? "+" : "") + Eco.format(step * unit * 100) + ")"), c -> {
					long delta = step * unit * (c.shift() ? 100 : 1);
					long v;
					try {
						v = Math.addExact(price.value, delta);
					} catch (ArithmeticException e) {
						v = delta > 0 ? Long.MAX_VALUE / 4 : 0;
					}
					price.value = Math.clamp(v, 0, Long.MAX_VALUE / 4);
				});
			}
		}
	}

	private static String priceText(Price p) {
		return p.value <= 0 ? (p.allowZero ? "disabled" : "-") : Eco.format(p.value);
	}

	private static ItemStack stepIcon(boolean plus, String label, String extra) {
		ItemStack base = new ItemStack(plus ? Items.STAINED_GLASS_PANE.lime() : Items.STAINED_GLASS_PANE.red());
		List<Component> lore = extra == null ? List.of() : List.of(Icons.line(extra, ChatFormatting.GRAY));
		return Icons.of(base, label, plus ? ChatFormatting.GREEN : ChatFormatting.RED, lore);
	}

	private void askQuantity() {
		ChatInput.request(player, "Type the quantity (1-" + effectiveMax() + "):", text -> {
			try {
				state.quantity = Math.clamp(Integer.parseInt(text.trim()), 1, effectiveMax());
			} catch (NumberFormatException e) {
				player.sendSystemMessage(Msg.err("Invalid number."));
			}
			open(player, state);
		}, () -> open(player, state));
	}

	private void askPrice(Price price) {
		ChatInput.request(player, "Type the " + price.label.toLowerCase(Locale.ROOT) + " (e.g. 10 or 2.50):", text -> {
			long v = Eco.parse(text);
			if (v < 0 || (v == 0 && !price.allowZero)) player.sendSystemMessage(Msg.err("Invalid amount."));
			else price.value = Math.min(v, Long.MAX_VALUE / 4);
			open(player, state);
		}, () -> open(player, state));
	}

	@Override
	protected void onInventoryClick(int inventorySlot, ItemStack stack, Click click) {
		if (!state.itemSelectable || stack.isEmpty()) return;
		if (ItemUtil.blacklisted(stack)) {
			player.sendSystemMessage(Msg.err("This item can't be sold."));
			return;
		}
		boolean sameItem = !state.item.isEmpty() && ItemUtil.same(state.item, stack);
		state.item = stack.copyWithCount(1);
		if (state.quantityFromInventory) {
			// Left click: the clicked stack; Shift: all identical items; repeated right click on the same item: adds up
			int total = ItemUtil.count(player, state.item);
			int q = click.shift() ? total : sameItem && click.right() ? state.quantity + stack.getCount() : stack.getCount();
			state.quantity = Math.clamp(q, 1, effectiveMax());
		} else {
			state.quantity = Math.clamp(stack.getCount(), 1, state.maxQuantity);
		}
	}
}
