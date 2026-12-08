package dev.economymod.command;

import dev.economymod.economy.Eco;
import dev.economymod.service.AdminShopService;
import dev.economymod.service.AuctionService;
import dev.economymod.service.ShopService;
import dev.economymod.storage.Database;
import dev.economymod.storage.ItemCodec;
import dev.economymod.util.Msg;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.UUID;

/**
 * /economymod check: diagnostica per gli admin. Controlla valuta, serializzazione degli oggetti e database
 * senza modificare i conti dei giocatori né i dati reali (le righe di prova vengono rimosse).
 */
final class SelfTest {
	private SelfTest() {}

	static int run(CommandSourceStack src) {
		int ok = 0, fail = 0;

		// 1. Valuta
		if (Eco.available()) {
			long raw = Eco.parse("12.50");
			String back = Eco.format(raw);
			boolean good = raw > 0 && Eco.parse(back) == raw;
			report(src, good, "Currency: \"12.50\" = " + raw + " raw units = " + back + " (unit: " + Eco.unit() + ")");
			if (good) ok++; else fail++;
		} else {
			report(src, false, "Currency unavailable (Savs Common Economy missing or wrong currency in config)");
			fail++;
		}

		// 2. Oggetti con componenti (nome, incantesimo, durabilità)
		try {
			ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
			sword.set(DataComponents.CUSTOM_NAME, Component.literal("Test sword"));
			sword.set(DataComponents.DAMAGE, 42);
			var sharpness = src.getServer().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
			ItemEnchantments.Mutable ench = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
			ench.set(sharpness, 5);
			sword.set(DataComponents.ENCHANTMENTS, ench.toImmutable());
			byte[] data = ItemCodec.encode(sword);
			ItemStack decoded = ItemCodec.decode(data);
			boolean good = ItemStack.isSameItemSameComponents(sword, decoded);
			report(src, good, "Item serialization: " + data.length + " bytes, components " + (good ? "identical" : "DIFFERENT"));
			if (good) ok++; else fail++;

			// 3. Database: scrittura, lettura e rimozione di una riga di prova
			UUID fake = new UUID(0, 0xEC0L);
			long id = Database.get().insertCollection(fake, sword, 3, "check");
			var rows = Database.get().collection(fake);
			boolean dbGood = rows.size() == 1 && rows.getFirst().count == 3 && ItemStack.isSameItemSameComponents(rows.getFirst().item, sword);
			Database.get().updateCollectionCount(id, 0);
			dbGood &= Database.get().collectionCount(fake) == 0;
			// Trade escrow table (schema v2)
			long escrow = Database.get().insertEscrow(fake, sword, 1);
			dbGood &= escrow > 0;
			Database.get().updateEscrowCount(escrow, 0);
			report(src, dbGood, "Database: write/read/delete (incl. trade escrow) " + (dbGood ? "correct" : "WRONG"));
			if (dbGood) ok++; else fail++;
		} catch (Exception e) {
			report(src, false, "Error: " + e);
			fail++;
		}

		src.sendSystemMessage(Msg.info("Loaded data: " + ShopService.all().size() + " player shops, "
				+ AdminShopService.all().size() + " server shops, "
				+ AuctionService.list(AuctionService.Sort.ENDING, null).size() + " active auctions."));
		src.sendSystemMessage(fail == 0 ? Msg.ok("Check completed: " + ok + "/" + ok + " checks passed.")
				: Msg.err("Check: " + fail + " checks failed."));
		return fail == 0 ? 1 : 0;
	}

	private static void report(CommandSourceStack src, boolean good, String text) {
		src.sendSystemMessage(good ? Msg.ok("OK  " + text) : Msg.err("FAIL  " + text));
	}
}
