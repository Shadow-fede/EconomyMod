package dev.economymod.util;

import me.lucko.fabric.api.permissions.v0.Options;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

/**
 * The only place that uses fabric-permissions-api (provided by LuckPerms). It is loaded only if the
 * library is present (see {@link Perms#API_PRESENT}). Only methods available in every 0.7.x release are used.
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
