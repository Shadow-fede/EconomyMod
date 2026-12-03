package dev.economymod.util;

import me.lucko.fabric.api.permissions.v0.Options;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

/**
 * Unico punto che usa fabric-permissions-api (fornita da LuckPerms). Viene caricata solo se la
 * libreria è presente (vedi {@link Perms#API_PRESENT}). Si usano solo metodi presenti in tutte le 0.7.x.
 */
final class PermissionBridge {
	private PermissionBridge() {}

	static TriState value(SharedSuggestionProvider source, String node) {
		return Permissions.getPermissionValue(source, node);
	}

	static TriState value(Entity entity, String node) {
		return Permissions.getPermissionValue(entity, node);
	}

	static Optional<String> option(Entity entity, String key) {
		return Options.get(entity, key, s -> s);
	}
}
