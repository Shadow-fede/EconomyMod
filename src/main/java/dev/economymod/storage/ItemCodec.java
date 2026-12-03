package dev.economymod.storage;

import com.mojang.serialization.Dynamic;
import dev.economymod.EconomyMod;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

/**
 * Serializza gli ItemStack (con tutti i componenti: incantesimi, nomi, contenuto shulker...) in NBT binario.
 * Ogni blob contiene la DataVersion di Minecraft: dopo un aggiornamento del gioco gli oggetti vengono
 * convertiti con il DataFixer vanilla, come avviene per i bauli nel mondo.
 */
public final class ItemCodec {
	private ItemCodec() {}

	private static MinecraftServer server;
	private static RegistryOps<Tag> ops;

	static void init(MinecraftServer srv) {
		server = srv;
		ops = srv.registryAccess().createSerializationContext(NbtOps.INSTANCE);
	}

	private static int currentVersion() {
		return SharedConstants.getCurrentVersion().dataVersion().version();
	}

	/** Codifica una copia dell'oggetto con quantità 1 (la quantità si salva a parte). */
	public static byte[] encode(ItemStack stack) {
		if (stack == null || stack.isEmpty()) return null;
		Tag item = ItemStack.CODEC.encodeStart(ops, stack.copyWithCount(1)).getOrThrow();
		CompoundTag root = new CompoundTag();
		root.putInt("DataVersion", currentVersion());
		root.put("item", item);
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes)) {
			NbtIo.write(root, out);
			out.flush();
			return bytes.toByteArray();
		} catch (Exception e) {
			throw new IllegalStateException("Unable to serialize item", e);
		}
	}

	/** Decodifica un oggetto (quantità 1); restituisce EMPTY se non leggibile. */
	public static ItemStack decode(byte[] data) {
		if (data == null || data.length == 0) return ItemStack.EMPTY;
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
			CompoundTag root = NbtIo.read(in, NbtAccounter.unlimitedHeap());
			int version = root.getIntOr("DataVersion", currentVersion());
			Tag item = root.get("item");
			if (item == null) return ItemStack.EMPTY;
			if (version < currentVersion()) {
				item = server.getFixerUpper().update(References.ITEM_STACK, new Dynamic<>(NbtOps.INSTANCE, item),
						version, currentVersion()).getValue();
			}
			return ItemStack.CODEC.parse(ops, item)
					.resultOrPartial(err -> EconomyMod.LOGGER.warn("Invalid item in database: {}", err))
					.orElse(ItemStack.EMPTY);
		} catch (Exception e) {
			EconomyMod.LOGGER.error("Unable to read an item from the database", e);
			return ItemStack.EMPTY;
		}
	}
}
