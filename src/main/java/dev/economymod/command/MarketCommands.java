package dev.economymod.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.economymod.config.ModConfig;
import dev.economymod.economy.Eco;
import dev.economymod.gui.*;
import dev.economymod.model.AdminShop;
import dev.economymod.model.Auction;
import dev.economymod.model.PlayerShop;
import dev.economymod.service.AdminShopService;
import dev.economymod.service.AuctionService;
import dev.economymod.service.LeaderboardExporter;
import dev.economymod.service.ShopService;
import dev.economymod.service.TradeService;
import dev.economymod.storage.Database;
import dev.economymod.util.ItemUtil;
import dev.economymod.util.Msg;
import dev.economymod.util.Perms;
import dev.economymod.util.TimeUtil;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * Commands: /market, /shops, /playershop (/pshop), /servershop, /ah (/auction), /trade, /collect, /economymod.
 * "/shop", "/sell" and "/worth" are left to Savs Common Economy (its chest shops).
 */
public final class MarketCommands {
	private MarketCommands() {}

	private static final SuggestionProvider<CommandSourceStack> OWNERS = (ctx, b) ->
			SharedSuggestionProvider.suggest(ShopService.all().stream().map(s -> s.ownerName).distinct(), b);

	private static final SuggestionProvider<CommandSourceStack> MY_SHOPS = (ctx, b) -> {
		ServerPlayer p = ctx.getSource().getPlayer();
		return SharedSuggestionProvider.suggest(p == null ? List.<String>of()
				: ShopService.byOwner(p.getUUID()).stream().map(s -> s.name).toList(), b);
	};

	private static final SuggestionProvider<CommandSourceStack> ADMIN_SHOPS = (ctx, b) ->
			SharedSuggestionProvider.suggest(AdminShopService.all().stream().map(s -> s.id), b);

	private static final SuggestionProvider<CommandSourceStack> MY_AUCTIONS = (ctx, b) -> {
		ServerPlayer p = ctx.getSource().getPlayer();
		boolean mod = p != null && AuctionService.isModerator(p);
		return SharedSuggestionProvider.suggest(AuctionService.list(AuctionService.Sort.NEWEST, mod || p == null ? null : p.getUUID())
				.stream().map(a -> String.valueOf(a.id)), b);
	};

	/** Registry context for item arguments (set on every registration). */
	private static CommandBuildContext buildContext;

	public static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext context) {
		buildContext = context;
		alias(d, MarketCommands::market, "market");
		alias(d, MarketCommands::shops, "shops");
		alias(d, MarketCommands::playerShop, "playershop", "pshop");
		alias(d, MarketCommands::serverShop, "servershop");
		alias(d, MarketCommands::auction, "ah", "auction");
		alias(d, MarketCommands::collect, "collect");
		alias(d, MarketCommands::trade, "trade");
		d.register(admin());
	}

	/** Registers the same tree under several names (Brigadier redirects don't run the bare command). */
	private static void alias(CommandDispatcher<CommandSourceStack> d, Function<String, LiteralArgumentBuilder<CommandSourceStack>> tree, String... names) {
		for (String n : names) d.register(tree.apply(n));
	}

	private static int run(CommandContext<CommandSourceStack> ctx, Consumer<ServerPlayer> action) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		if (!Eco.available()) {
			p.sendSystemMessage(Msg.err("Economy unavailable: Savs Common Economy is not loaded or the currency doesn't exist."));
			return 0;
		}
		action.accept(p);
		return 1;
	}

	// ---------------------------------------------------------------- /market

	private static LiteralArgumentBuilder<CommandSourceStack> market(String name) {
		return literal(name).requires(Perms.require(Perms.MARKET, () -> ModConfig.get().marketPermissionLevel))
				.executes(ctx -> run(ctx, MarketMenu::open));
	}

	// ---------------------------------------------------------------- /shops [player]

	private static LiteralArgumentBuilder<CommandSourceStack> shops(String name) {
		return literal(name).requires(Perms.require(Perms.SHOP_USE, () -> ModConfig.get().shopUsePermissionLevel))
				.executes(ctx -> run(ctx, p -> PlayerShopsMenu.open(p, null, 0)))
				.then(argument("player", StringArgumentType.word()).suggests(OWNERS)
						.executes(ctx -> run(ctx, p -> openOwner(p, StringArgumentType.getString(ctx, "player")))));
	}

	private static void openOwner(ServerPlayer p, String owner) {
		List<PlayerShop> list = ShopService.byOwnerName(owner);
		if (list.isEmpty()) p.sendSystemMessage(Msg.err(owner + " has no shops."));
		else if (list.size() == 1) ShopViewMenu.open(p, list.getFirst().id, 0);
		else PlayerShopsMenu.open(p, owner, 0);
	}

	// ---------------------------------------------------------------- /playershop

	private static LiteralArgumentBuilder<CommandSourceStack> playerShop(String name) {
		Predicate<CommandSourceStack> create = Perms.require(Perms.SHOP_CREATE, () -> ModConfig.get().shopCreatePermissionLevel);
		return literal(name).requires(Perms.require(Perms.SHOP_USE, () -> ModConfig.get().shopUsePermissionLevel))
				.executes(ctx -> run(ctx, p -> {
					if (Perms.check(p, Perms.SHOP_CREATE, ModConfig.get().shopCreatePermissionLevel)) MyShopsMenu.open(p);
					else PlayerShopsMenu.open(p, null, 0);
				}))
				.then(literal("create").requires(create)
						.then(argument("name", StringArgumentType.greedyString())
								.executes(ctx -> run(ctx, p -> {
									PlayerShop s = ShopService.create(p, StringArgumentType.getString(ctx, "name"));
									if (s != null) ShopManageMenu.open(p, s.id, 0);
								}))))
				.then(literal("manage").requires(create)
						.executes(ctx -> run(ctx, MyShopsMenu::open))
						.then(argument("name", StringArgumentType.greedyString()).suggests(MY_SHOPS)
								.executes(ctx -> run(ctx, p -> {
									PlayerShop s = ShopService.find(p.getUUID(), StringArgumentType.getString(ctx, "name"));
									if (s == null) p.sendSystemMessage(Msg.err("You don't have a shop with that name."));
									else ShopManageMenu.open(p, s.id, 0);
								}))))
				.then(literal("delete").requires(create)
						.then(argument("name", StringArgumentType.greedyString()).suggests(MY_SHOPS)
								.executes(ctx -> run(ctx, p -> {
									PlayerShop s = ShopService.find(p.getUUID(), StringArgumentType.getString(ctx, "name"));
									if (s == null) p.sendSystemMessage(Msg.err("You don't have a shop with that name."));
									else ConfirmMenu.open(p, new ItemStack(Items.CHEST),
											"Delete shop '" + s.name + "'?", pl -> ShopService.delete(pl, s), null);
								}))))
				.then(literal("open")
						.then(argument("player", StringArgumentType.word()).suggests(OWNERS)
								.executes(ctx -> run(ctx, p -> openOwner(p, StringArgumentType.getString(ctx, "player"))))));
	}

	// ---------------------------------------------------------------- /servershop

	private static LiteralArgumentBuilder<CommandSourceStack> serverShop(String name) {
		Predicate<CommandSourceStack> manage = Perms.require(Perms.ADMINSHOP_MANAGE, () -> ModConfig.get().adminPermissionLevel);
		return literal(name).requires(Perms.require(Perms.ADMINSHOP_USE, () -> ModConfig.get().adminShopUsePermissionLevel))
				.executes(ctx -> run(ctx, p -> AdminShopsMenu.open(p, 0)))
				.then(literal("open").then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
						.executes(ctx -> run(ctx, p -> AdminShopMenu.open(p, StringArgumentType.getString(ctx, "id"), false, 0)))))
				.then(literal("create").requires(manage)
						.then(argument("id", StringArgumentType.word())
								.executes(ctx -> createAdminShop(ctx, StringArgumentType.getString(ctx, "id"), null))
								.then(argument("name", StringArgumentType.greedyString())
										.executes(ctx -> createAdminShop(ctx, StringArgumentType.getString(ctx, "id"),
												StringArgumentType.getString(ctx, "name"))))))
				.then(literal("edit").requires(manage)
						.then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
								.executes(ctx -> run(ctx, p -> AdminShopMenu.open(p, StringArgumentType.getString(ctx, "id"), true, 0)))))
				.then(literal("delete").requires(manage)
						.then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
								.executes(ctx -> {
									AdminShop s = AdminShopService.get(StringArgumentType.getString(ctx, "id"));
									if (s == null) {
										ctx.getSource().sendFailure(Component.literal("Unknown shop."));
										return 0;
									}
									AdminShopService.delete(s);
									ctx.getSource().sendSuccess(() -> Msg.ok("Shop '" + s.displayName + "' deleted."), true);
									return 1;
								})))
				// /servershop add <id> <amount> <buy> <sell>: adds the item held in the main hand
				.then(literal("add").requires(manage)
						.then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
								.then(argument("amount", IntegerArgumentType.integer(1, 2304))
										.then(argument("buy", StringArgumentType.word())
												.then(argument("sell", StringArgumentType.word())
														.executes(ctx -> run(ctx, p -> addHeld(p, StringArgumentType.getString(ctx, "id"),
																IntegerArgumentType.getInteger(ctx, "amount"),
																StringArgumentType.getString(ctx, "buy"),
																StringArgumentType.getString(ctx, "sell")))))))))
				// /servershop set <id> <item> <amount> <buy> <sell>: works from the console too (bulk imports).
				// Adds the item, or updates its prices if the shop already sells it in the same lot size.
				.then(literal("set").requires(manage)
						.then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
								.then(argument("item", ItemArgument.item(buildContext))
										.then(argument("amount", IntegerArgumentType.integer(1, 2304))
												.then(argument("buy", StringArgumentType.word())
														.then(argument("sell", StringArgumentType.word())
																.executes(MarketCommands::setItem)))))))
				// /servershop icon <id> <item>: sets the icon shown in the shop list
				.then(literal("icon").requires(manage)
						.then(argument("id", StringArgumentType.word()).suggests(ADMIN_SHOPS)
								.then(argument("item", ItemArgument.item(buildContext))
										.executes(ctx -> {
											AdminShop s = AdminShopService.get(StringArgumentType.getString(ctx, "id"));
											if (s == null) {
												ctx.getSource().sendFailure(Component.literal("Unknown shop."));
												return 0;
											}
											s.icon = ItemArgument.getItem(ctx, "item").createItemStack(1);
											AdminShopService.update(s);
											ctx.getSource().sendSuccess(() -> Msg.ok("Icon of '" + s.displayName + "' updated."), true);
											return 1;
										}))));
	}

	/** Parses a price argument: "0" or "-" = disabled, otherwise a positive amount; -1 if invalid. */
	private static long price(String text) {
		return text.equals("0") || text.equals("-") ? 0 : Eco.parse(text);
	}

	private static int setItem(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack src = ctx.getSource();
		if (!Eco.available()) {
			src.sendFailure(Component.literal("Economy unavailable: Savs Common Economy is not loaded or the currency doesn't exist."));
			return 0;
		}
		AdminShop s = AdminShopService.get(StringArgumentType.getString(ctx, "id"));
		if (s == null) {
			src.sendFailure(Component.literal("Unknown shop: " + StringArgumentType.getString(ctx, "id")));
			return 0;
		}
		ItemStack item = ItemArgument.getItem(ctx, "item").createItemStack(1);
		int amount = IntegerArgumentType.getInteger(ctx, "amount");
		long buy = price(StringArgumentType.getString(ctx, "buy"));
		long sell = price(StringArgumentType.getString(ctx, "sell"));
		if (buy < 0 || sell < 0 || (buy == 0 && sell == 0)) {
			src.sendFailure(Component.literal("Invalid prices (use 0 or - to disable buying or selling)."));
			return 0;
		}
		if (buy > 0 && sell > buy) {
			// Otherwise players could buy and sell back the same item for a profit
			src.sendFailure(Component.literal("The sell price can't be higher than the buy price."));
			return 0;
		}
		int before = s.items.size();
		if (AdminShopService.upsertItem(s, item, amount, buy, sell) == null) {
			src.sendFailure(Component.literal("The shop '" + s.displayName + "' is full."));
			return 0;
		}
		String what = ItemUtil.describe(item, amount) + " in '" + s.displayName + "' (buy " + (buy > 0 ? Eco.format(buy) : "-")
				+ ", sell " + (sell > 0 ? Eco.format(sell) : "-") + ")";
		src.sendSuccess(() -> Msg.ok((s.items.size() > before ? "Added " : "Updated ") + what + "."), false);
		return 1;
	}

	private static int createAdminShop(CommandContext<CommandSourceStack> ctx, String id, String display) {
		AdminShop s = AdminShopService.create(id, display);
		if (s == null) {
			ctx.getSource().sendFailure(Component.literal("Invalid or already used id (use a-z, 0-9, _ or -)."));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Msg.ok("Server shop '" + s.displayName + "' created (id: " + s.id + ")."), true);
		ServerPlayer p = ctx.getSource().getPlayer();
		if (p != null) AdminShopMenu.open(p, s.id, true, 0);
		return 1;
	}

	private static void addHeld(ServerPlayer p, String shopId, int amount, String buyText, String sellText) {
		AdminShop s = AdminShopService.get(shopId);
		if (s == null) {
			p.sendSystemMessage(Msg.err("Unknown shop."));
			return;
		}
		ItemStack held = p.getMainHandItem();
		if (held.isEmpty()) {
			p.sendSystemMessage(Msg.err("Hold the item you want to add."));
			return;
		}
		long buy = buyText.equals("0") || buyText.equals("-") ? 0 : Eco.parse(buyText);
		long sell = sellText.equals("0") || sellText.equals("-") ? 0 : Eco.parse(sellText);
		if (buy < 0 || sell < 0 || (buy == 0 && sell == 0)) {
			p.sendSystemMessage(Msg.err("Invalid prices (use 0 or - to disable buying or selling)."));
			return;
		}
		if (AdminShopService.addItem(s, held, amount, buy, sell) == null) p.sendSystemMessage(Msg.err("The shop is full."));
		else p.sendSystemMessage(Msg.ok("Added " + ItemUtil.describe(held, amount) + " to '" + s.displayName + "'."));
	}

	// ---------------------------------------------------------------- /ah

	private static LiteralArgumentBuilder<CommandSourceStack> auction(String name) {
		Predicate<CommandSourceStack> sell = Perms.require(Perms.AUCTION_SELL, () -> ModConfig.get().auctionSellPermissionLevel);
		return literal(name).requires(Perms.require(Perms.AUCTION_USE, () -> ModConfig.get().auctionUsePermissionLevel))
				.executes(ctx -> run(ctx, p -> AuctionHouseMenu.open(p, AuctionHouseMenu.Filter.ALL, AuctionService.Sort.ENDING, 0)))
				// /ah sell → GUI; /ah sell <price> <duration> [quantity] → item in hand
				.then(literal("sell").requires(sell)
						.executes(ctx -> run(ctx, p -> {
							ItemStack held = p.getMainHandItem();
							AuctionCreate.open(p, held, held.getCount());
						}))
						.then(argument("price", StringArgumentType.word())
								.then(argument("duration", StringArgumentType.word())
										.executes(ctx -> run(ctx, p -> quickSell(p, StringArgumentType.getString(ctx, "price"),
												StringArgumentType.getString(ctx, "duration"), -1)))
										.then(argument("quantity", IntegerArgumentType.integer(1))
												.executes(ctx -> run(ctx, p -> quickSell(p, StringArgumentType.getString(ctx, "price"),
														StringArgumentType.getString(ctx, "duration"), IntegerArgumentType.getInteger(ctx, "quantity"))))))))
				.then(literal("view").then(argument("id", LongArgumentType.longArg(1))
						.executes(ctx -> run(ctx, p -> AuctionMenu.open(p, LongArgumentType.getLong(ctx, "id"))))))
				.then(literal("bid").then(argument("id", LongArgumentType.longArg(1))
						.then(argument("amount", StringArgumentType.word())
								.executes(ctx -> run(ctx, p -> {
									Auction a = AuctionService.get(LongArgumentType.getLong(ctx, "id"));
									long v = Eco.parse(StringArgumentType.getString(ctx, "amount"));
									if (a == null) p.sendSystemMessage(Msg.err("Unknown or ended auction."));
									else if (v <= 0) p.sendSystemMessage(Msg.err("Invalid amount."));
									else AuctionService.bid(p, a, v);
								})))))
				.then(literal("mine").executes(ctx -> run(ctx, p -> AuctionHouseMenu.open(p, AuctionHouseMenu.Filter.MINE, AuctionService.Sort.ENDING, 0))))
				.then(literal("cancel").then(argument("id", LongArgumentType.longArg(1)).suggests(MY_AUCTIONS)
						.executes(ctx -> run(ctx, p -> {
							Auction a = AuctionService.get(LongArgumentType.getLong(ctx, "id"));
							if (a == null) p.sendSystemMessage(Msg.err("Unknown or ended auction."));
							else AuctionService.cancel(p, a);
						}))));
	}

	private static void quickSell(ServerPlayer p, String priceText, String durationText, int quantity) {
		ItemStack held = p.getMainHandItem();
		if (held.isEmpty()) {
			p.sendSystemMessage(Msg.err("Hold the item you want to auction."));
			return;
		}
		long price = Eco.parse(priceText);
		if (price <= 0) {
			p.sendSystemMessage(Msg.err("Invalid price."));
			return;
		}
		long duration = TimeUtil.parseDuration(durationText);
		if (duration <= 0) {
			p.sendSystemMessage(Msg.err("Invalid duration: use e.g. 30m, 2h, 1d, 1d12h."));
			return;
		}
		int q = quantity > 0 ? quantity : held.getCount();
		AuctionService.create(p, held.copy(), q, price, duration);
	}

	// ---------------------------------------------------------------- /trade

	private static final SuggestionProvider<CommandSourceStack> REQUESTERS = (ctx, b) -> {
		ServerPlayer p = ctx.getSource().getPlayer();
		return SharedSuggestionProvider.suggest(p == null ? List.<String>of() : TradeService.incomingNames(p.getUUID()), b);
	};

	private static final SuggestionProvider<CommandSourceStack> OTHER_PLAYERS = (ctx, b) -> {
		ServerPlayer self = ctx.getSource().getPlayer();
		return SharedSuggestionProvider.suggest(ctx.getSource().getServer().getPlayerList().getPlayers().stream()
				.filter(p -> self == null || !p.getUUID().equals(self.getUUID())).map(ServerPlayer::getPlainTextName), b);
	};

	private static LiteralArgumentBuilder<CommandSourceStack> trade(String name) {
		return literal(name).requires(Perms.require(Perms.TRADE, () -> ModConfig.get().tradePermissionLevel))
				.executes(ctx -> run(ctx, p -> TradePlayersMenu.open(p, 0)))
				.then(literal("accept")
						.executes(ctx -> run(ctx, p -> TradeService.accept(p, null)))
						.then(argument("player", StringArgumentType.word()).suggests(REQUESTERS)
								.executes(ctx -> run(ctx, p -> TradeService.accept(p, StringArgumentType.getString(ctx, "player"))))))
				.then(literal("deny")
						.executes(ctx -> run(ctx, p -> TradeService.deny(p, null)))
						.then(argument("player", StringArgumentType.word()).suggests(REQUESTERS)
								.executes(ctx -> run(ctx, p -> TradeService.deny(p, StringArgumentType.getString(ctx, "player"))))))
				.then(literal("cancel").executes(ctx -> run(ctx, TradeService::cancel)))
				.then(argument("player", StringArgumentType.word()).suggests(OTHER_PLAYERS)
						.executes(ctx -> run(ctx, p -> {
							String n = StringArgumentType.getString(ctx, "player");
							ServerPlayer target = p.level().getServer().getPlayerList().getPlayerByName(n);
							if (target == null) p.sendSystemMessage(Msg.err(n + " is not online."));
							else TradeService.request(p, target);
						})));
	}

	// ---------------------------------------------------------------- /collect

	private static LiteralArgumentBuilder<CommandSourceStack> collect(String name) {
		return literal(name).requires(Perms.require(Perms.MARKET, () -> ModConfig.get().marketPermissionLevel))
				.executes(ctx -> run(ctx, p -> CollectionMenu.open(p, 0)));
	}

	// ---------------------------------------------------------------- /economymod

	private static LiteralArgumentBuilder<CommandSourceStack> admin() {
		return literal("economymod").requires(Perms.require(Perms.ADMIN, () -> ModConfig.get().adminPermissionLevel))
				.then(literal("reload").executes(ctx -> {
					ModConfig.load();
					ctx.getSource().sendSuccess(() -> Msg.ok("Configuration reloaded."), true);
					return 1;
				}))
				.then(literal("check").executes(ctx -> SelfTest.run(ctx.getSource())))
				.then(literal("leaderboard").executes(ctx -> {
					int n = LeaderboardExporter.export(ctx.getSource().getServer());
					if (n < 0) {
						ctx.getSource().sendFailure(Msg.err("Economy system unavailable: leaderboard not exported."));
						return 0;
					}
					String path = LeaderboardExporter.outputPath().toString();
					ctx.getSource().sendSuccess(() -> Msg.ok("Leaderboard exported (" + n + " players) to " + path), true);
					return 1;
				}))
				.then(literal("log")
						.executes(ctx -> showLog(ctx.getSource(), null, "everyone"))
						.then(argument("player", StringArgumentType.word()).suggests((c, b) ->
										SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
								.executes(ctx -> {
									String n = StringArgumentType.getString(ctx, "player");
									UUID id = resolve(ctx.getSource(), n);
									if (id == null) {
										ctx.getSource().sendFailure(Component.literal("Unknown player: " + n));
										return 0;
									}
									return showLog(ctx.getSource(), id, n);
								})));
	}

	private static UUID resolve(CommandSourceStack src, String name) {
		ServerPlayer online = src.getServer().getPlayerList().getPlayerByName(name);
		if (online != null) return online.getUUID();
		for (PlayerShop s : ShopService.all()) if (s.ownerName.equalsIgnoreCase(name)) return s.owner;
		return null;
	}

	private static int showLog(CommandSourceStack src, UUID player, String label) {
		List<Database.LogEntry> list = Database.get().recentLog(player, 15);
		src.sendSystemMessage(Msg.info("Latest transactions (" + label + "):"));
		if (list.isEmpty()) src.sendSystemMessage(Component.literal("  none"));
		for (Database.LogEntry e : list) {
			src.sendSystemMessage(Component.literal("  " + TimeUtil.date(e.time()) + " " + e.type() + " "
					+ (e.actorName() == null ? "-" : e.actorName()) + (e.targetName() != null ? " → " + e.targetName() : "")
					+ (e.item() != null ? " " + e.quantity() + "x " + e.item() : "")
					+ (e.amount() != 0 ? " " + Eco.format(e.amount()) : "")));
		}
		return list.size();
	}
}
