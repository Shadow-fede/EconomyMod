package dev.economymod;

import dev.economymod.command.MarketCommands;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.service.AdminShopService;
import dev.economymod.service.AuctionService;
import dev.economymod.service.LeaderboardExporter;
import dev.economymod.service.Mailbox;
import dev.economymod.service.ShopService;
import dev.economymod.service.TradeService;
import dev.economymod.storage.Database;
import dev.economymod.util.ChatInput;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class EconomyMod implements ModInitializer {
	public static final String MOD_ID = "economymod";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private int tickCounter;
	private boolean ready;

	@Override
	public void onInitialize() {
		ModConfig.load();

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Database.open(server);
			Eco.init(server);
			ShopService.load();
			AdminShopService.load();
			AuctionService.load();
			TradeService.recover();
			LeaderboardExporter.reset();
			ready = true;
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			if (ready) TradeService.cancelAll();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			ready = false;
			Database.close();
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> MarketCommands.register(dispatcher, registryAccess));

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (!ready) return;
			Eco.flushPending(handler.player);
			ShopService.refreshOwnerName(handler.player);
			Mailbox.notifyPending(handler.player);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ChatInput.cancel(handler.player.getUUID());
			if (ready) TradeService.onDisconnect(handler.player);
		});

		// Chat input answers (prices, names) are not shown in public chat
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) ->
				!ChatInput.handle(sender, message.signedContent()));

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (!ready || ++tickCounter % 20 != 0) return;
			ChatInput.tick();
			AuctionService.tick(server);
			TradeService.tick();
			LeaderboardExporter.tick(server);
		});

		LOGGER.info("EconomyMod loaded");
	}
}
