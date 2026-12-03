package dev.economymod.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * GUI a 6 righe con contenuto paginato (45 slot) e una barra di controllo in basso:
 * 45 = pagina precedente, 53 = pagina successiva, 46-52 liberi per i pulsanti della sottoclasse.
 */
public abstract class PagedMenu<T> extends BaseMenu {
	public static final int PAGE_SIZE = 45;
	protected static final int PREV = 45, NEXT = 53;

	protected int page;

	protected PagedMenu(int syncId, ServerPlayer player, int page) {
		super(syncId, player, 6);
		this.page = page;
	}

	protected abstract List<T> entries();

	protected abstract ItemStack icon(T entry);

	protected abstract void onEntryClick(T entry, Click click);

	/** Pulsanti della barra inferiore (slot 46-52). */
	protected abstract void drawControls();

	/** Testo mostrato al posto della lista vuota. */
	protected String emptyText() {
		return "Nothing to show";
	}

	@Override
	protected final void draw() {
		List<T> all = entries();
		int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		page = Math.clamp(page, 0, pages - 1);
		int from = page * PAGE_SIZE;
		for (int i = 0; i < PAGE_SIZE && from + i < all.size(); i++) {
			T entry = all.get(from + i);
			set(i, icon(entry), click -> onEntryClick(entry, click));
		}
		if (all.isEmpty()) set(22, Icons.of(Items.STAINED_GLASS_PANE.lightGray(), emptyText(), ChatFormatting.GRAY));
		drawControls();
		if (page > 0) set(PREV, Icons.of(Items.ARROW, "Previous page (" + page + "/" + pages + ")", ChatFormatting.YELLOW), c -> page--);
		if (page < pages - 1) set(NEXT, Icons.of(Items.ARROW, "Next page (" + (page + 2) + "/" + pages + ")", ChatFormatting.YELLOW), c -> page++);
		fill(45, 54);
	}
}
