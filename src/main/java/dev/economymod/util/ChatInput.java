package dev.economymod.util;

import dev.economymod.EconomyMod;
import dev.economymod.config.ModConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Asks the player to type a value in chat (exact price, shop name...).
 * The reply is intercepted and never shown in public chat. "cancel" aborts.
 */
public final class ChatInput {
	private ChatInput() {}

	private record Pending(Consumer<String> onInput, Runnable onCancel, Runnable onTimeout, long expiresAt) {}

	private static final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

	public static void request(ServerPlayer player, String prompt, Consumer<String> onInput, Runnable onCancel) {
		request(player, prompt, onInput, onCancel, null);
	}

	/** Like {@link #request(ServerPlayer, String, Consumer, Runnable)}, with an action to run if the time runs out. */
	public static void request(ServerPlayer player, String prompt, Consumer<String> onInput, Runnable onCancel, Runnable onTimeout) {
		player.closeContainer();
		int timeout = Math.max(10, ModConfig.get().chatInputTimeoutSeconds);
		pending.put(player.getUUID(), new Pending(onInput, onCancel, onTimeout, System.currentTimeMillis() + timeout * 1000L));
		player.sendSystemMessage(Msg.prefix().append(Component.literal(prompt).withStyle(ChatFormatting.YELLOW)));
		player.sendSystemMessage(Msg.info("Type it in chat (other players won't see it) or type 'cancel'. You have " + timeout + " seconds."));
	}

	/** Called for every chat message: true if it was an answer (and must therefore be hidden). */
	public static boolean handle(ServerPlayer player, String message) {
		Pending p = pending.remove(player.getUUID());
		if (p == null) return false;
		String text = message.trim();
		player.level().getServer().execute(() -> {
			try {
				if (text.equalsIgnoreCase("cancel")) {
					player.sendSystemMessage(Msg.info("Cancelled."));
					if (p.onCancel() != null) p.onCancel().run();
				} else {
					p.onInput().accept(text);
				}
			} catch (Exception e) {
				EconomyMod.LOGGER.error("Error while handling chat input", e);
				player.sendSystemMessage(Msg.err("An error occurred."));
			}
		});
		return true;
	}

	public static void tick() {
		if (pending.isEmpty()) return;
		long now = System.currentTimeMillis();
		Iterator<Map.Entry<UUID, Pending>> it = pending.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Pending> e = it.next();
			if (e.getValue().expiresAt() <= now) {
				it.remove();
				ServerPlayer p = dev.economymod.economy.Eco.server().getPlayerList().getPlayer(e.getKey());
				if (p != null) {
					p.sendSystemMessage(Msg.err("Time is up: operation cancelled."));
					Runnable r = e.getValue().onTimeout();
					if (r != null) {
						try {
							r.run();
						} catch (Exception ex) {
							EconomyMod.LOGGER.error("Error while handling chat input timeout", ex);
						}
					}
				}
			}
		}
	}

	public static void cancel(UUID player) {
		pending.remove(player);
	}
}
