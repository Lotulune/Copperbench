<#-- @formatter:off -->
package ${package}.network;

import ${package}.${JavaModName};

import net.minecraft.nbt.Tag;

<#-- Minecraft 1.20.1 and Fabric API 0.92: SavedData saves to a CompoundTag, packets are FabricPackets with a
     PacketType, and the player attachment is registered through the data attachment builder -->
public class ${JavaModName}Variables {
	<#if w.hasVariablesOfScope("PLAYER_LIFETIME") || w.hasVariablesOfScope("PLAYER_PERSISTENT")>
	public static final AttachmentType<PlayerVariables> PLAYER_VARIABLES = AttachmentRegistry.<PlayerVariables>builder()
			.persistent(PlayerVariables.CODEC).initializer(PlayerVariables::new)
			.buildAndRegister(new ResourceLocation(${JavaModName}.MODID, "player_variables"));
	</#if>

	<#if w.hasVariablesOfScope("GLOBAL_SESSION")>
		<#list variables as var>
			<#if var.getScope().name() == "GLOBAL_SESSION">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_SESSION")['init']?interpret/>
			</#if>
		</#list>
	</#if>

	public static void variablesLoad() {
		<#if w.hasVariablesOfScope("PLAYER_LIFETIME") || w.hasVariablesOfScope("PLAYER_PERSISTENT")>
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
				ServerPlayNetworking.send(handler.player, new PlayerVariablesSyncMessage(handler.player.getAttachedOrCreate(PLAYER_VARIABLES))));

		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
				ServerPlayNetworking.send(newPlayer, new PlayerVariablesSyncMessage(newPlayer.getAttachedOrCreate(PLAYER_VARIABLES))));

		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
				ServerPlayNetworking.send(player, new PlayerVariablesSyncMessage(player.getAttachedOrCreate(PLAYER_VARIABLES))));

		ServerTickEvents.END_SERVER_TICK.register((server) -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				PlayerVariables vars = player.getAttached(PLAYER_VARIABLES);
				if (vars != null && vars._syncDirty) {
					ServerPlayNetworking.send(player, new PlayerVariablesSyncMessage(vars));
					vars._syncDirty = false;
				}
			}
		});

		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
			PlayerVariables original = oldPlayer.getAttachedOrCreate(PLAYER_VARIABLES);
			PlayerVariables clone = new PlayerVariables();
			<#list variables as var>
				<#if var.getScope().name() == "PLAYER_PERSISTENT">
				clone.${var.getName()} = original.${var.getName()};
				</#if>
			</#list>
			if (alive) {
				<#list variables as var>
					<#if var.getScope().name() == "PLAYER_LIFETIME">
					clone.${var.getName()} = original.${var.getName()};
					</#if>
				</#list>
			}
			newPlayer.setAttached(PLAYER_VARIABLES, clone);
		});
		</#if>

		<#if w.hasVariablesOfScope("GLOBAL_WORLD") || w.hasVariablesOfScope("GLOBAL_MAP")>
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayNetworking.send(handler.player, new SavedDataSyncMessage(0, MapVariables.get(handler.player.level())));
			ServerPlayNetworking.send(handler.player, new SavedDataSyncMessage(1, WorldVariables.get(handler.player.level())));
		});

		ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
				ServerPlayNetworking.send(player, new SavedDataSyncMessage(1, WorldVariables.get(destination))));

		ServerTickEvents.END_WORLD_TICK.register((level) -> {
			WorldVariables worldVariables = WorldVariables.get(level);
			if (worldVariables._syncDirty) {
				level.players().forEach(player -> ServerPlayNetworking.send(player, new SavedDataSyncMessage(1, worldVariables)));
				worldVariables._syncDirty = false;
			}

			MapVariables mapVariables = MapVariables.get(level);
			if (mapVariables._syncDirty) {
				level.getServer().getPlayerList().getPlayers().forEach(player -> ServerPlayNetworking.send(player, new SavedDataSyncMessage(0, mapVariables)));
				mapVariables._syncDirty = false;
			}
		});
		</#if>
	}

	<#if w.hasVariablesOfScope("GLOBAL_WORLD") || w.hasVariablesOfScope("GLOBAL_MAP")>
	public static class WorldVariables extends SavedData {

		public static final String DATA_NAME = "${modid}_worldvars";

		boolean _syncDirty = false;

		<#list variables as var>
			<#if var.getScope().name() == "GLOBAL_WORLD">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_WORLD")['init']?interpret/>
			</#if>
		</#list>

		public static WorldVariables load(CompoundTag tag) {
			WorldVariables data = new WorldVariables();
			data.read(tag);
			return data;
		}

		public void read(CompoundTag nbt) {
			<#list variables as var>
				<#if var.getScope().name() == "GLOBAL_WORLD">
					<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_WORLD")['read']?interpret/>
				</#if>
			</#list>
		}

		@Override public CompoundTag save(CompoundTag nbt) {
			<#list variables as var>
				<#if var.getScope().name() == "GLOBAL_WORLD">
					<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_WORLD")['write']?interpret/>
				</#if>
			</#list>
			return nbt;
		}

		public void markSyncDirty() {
			this.setDirty();
			this._syncDirty = true;
		}

		static WorldVariables clientSide = new WorldVariables();

		public static WorldVariables get(LevelAccessor world) {
			if (world instanceof ServerLevel level) {
				return level.getDataStorage().computeIfAbsent(WorldVariables::load, WorldVariables::new, DATA_NAME);
			} else {
				return clientSide;
			}
		}
	}

	public static class MapVariables extends SavedData {

		public static final String DATA_NAME = "${modid}_mapvars";

		boolean _syncDirty = false;

		<#list variables as var>
			<#if var.getScope().name() == "GLOBAL_MAP">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_MAP")['init']?interpret/>
			</#if>
		</#list>

		public static MapVariables load(CompoundTag tag) {
			MapVariables data = new MapVariables();
			data.read(tag);
			return data;
		}

		public void read(CompoundTag nbt) {
			<#list variables as var>
				<#if var.getScope().name() == "GLOBAL_MAP">
					<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_MAP")['read']?interpret/>
				</#if>
			</#list>
		}

		@Override public CompoundTag save(CompoundTag nbt) {
			<#list variables as var>
				<#if var.getScope().name() == "GLOBAL_MAP">
					<@var.getType().getScopeDefinition(generator.getWorkspace(), "GLOBAL_MAP")['write']?interpret/>
				</#if>
			</#list>
			return nbt;
		}

		public void markSyncDirty() {
			this.setDirty();
			this._syncDirty = true;
		}

		static MapVariables clientSide = new MapVariables();

		public static MapVariables get(LevelAccessor world) {
			if (world instanceof ServerLevelAccessor serverLevelAccessor) {
				return serverLevelAccessor.getLevel().getServer().getLevel(Level.OVERWORLD).getDataStorage()
						.computeIfAbsent(MapVariables::load, MapVariables::new, DATA_NAME);
			} else {
				return clientSide;
			}
		}
	}

	public record SavedDataSyncMessage(int dataType, CompoundTag data) implements FabricPacket {

		public static final PacketType<SavedDataSyncMessage> TYPE = PacketType.create(new ResourceLocation(${JavaModName}.MODID, "saved_data_sync"), SavedDataSyncMessage::read);

		public SavedDataSyncMessage(int dataType, SavedData data) {
			this(dataType, data.save(new CompoundTag()));
		}

		private static SavedDataSyncMessage read(FriendlyByteBuf buffer) {
			int dataType = buffer.readInt();
			CompoundTag data = buffer.readNbt();
			return new SavedDataSyncMessage(dataType, data == null ? new CompoundTag() : data);
		}

		@Override public void write(FriendlyByteBuf buffer) {
			buffer.writeInt(dataType);
			buffer.writeNbt(data);
		}

		@Override public PacketType<?> getType() {
			return TYPE;
		}

		<#-- Fabric runs typed client receivers on the client thread -->
		@Environment(EnvType.CLIENT) public static void handleData(SavedDataSyncMessage message, LocalPlayer player, PacketSender responseSender) {
			if (message.dataType == 0)
				MapVariables.clientSide.read(message.data);
			else
				WorldVariables.clientSide.read(message.data);
		}
	}
	</#if>

	<#if w.hasVariablesOfScope("PLAYER_LIFETIME") || w.hasVariablesOfScope("PLAYER_PERSISTENT")>
	<#assign playerVars = []>
	<#list variables as var>
		<#if var.getScope().name() == "PLAYER_LIFETIME" || var.getScope().name() == "PLAYER_PERSISTENT">
			<#assign playerVars = playerVars + [var]>
		</#if>
	</#list>
	public static class PlayerVariables {
		public static final Codec<PlayerVariables> CODEC = RecordCodecBuilder.create(builder -> builder.group(
		<#list playerVars as var>
			<#if var.getScope().name() == "PLAYER_LIFETIME">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "PLAYER_LIFETIME")['codec']?interpret/>
			<#elseif var.getScope().name() == "PLAYER_PERSISTENT">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "PLAYER_PERSISTENT")['codec']?interpret/>
			</#if><#sep>,
		</#list>
		).apply(builder, PlayerVariables::new));

		boolean _syncDirty = false;

		<#list variables as var>
			<#if var.getScope().name() == "PLAYER_LIFETIME">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "PLAYER_LIFETIME")['init']?interpret/>
			<#elseif var.getScope().name() == "PLAYER_PERSISTENT">
				<@var.getType().getScopeDefinition(generator.getWorkspace(), "PLAYER_PERSISTENT")['init']?interpret/>
			</#if>
		</#list>

		public PlayerVariables() {
		}

		public PlayerVariables(<#list playerVars as var>${var.getType().getJavaType(generator.getWorkspace())} ${var.getName()}<#sep>, </#list>) {
			<#list playerVars as var>
			this.${var.getName()} = ${var.getName()};
			</#list>
		}

		public void markSyncDirty() {
			_syncDirty = true;
		}
	}

	public record PlayerVariablesSyncMessage(PlayerVariables data) implements FabricPacket {

		public static final PacketType<PlayerVariablesSyncMessage> TYPE = PacketType.create(new ResourceLocation(${JavaModName}.MODID, "player_variables_sync"), PlayerVariablesSyncMessage::read);

		private static PlayerVariablesSyncMessage read(FriendlyByteBuf buffer) {
			CompoundTag tag = buffer.readNbt();
			PlayerVariables data = tag == null ? new PlayerVariables() : PlayerVariables.CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(PlayerVariables::new);
			return new PlayerVariablesSyncMessage(data);
		}

		@Override public void write(FriendlyByteBuf buffer) {
			buffer.writeNbt((CompoundTag) PlayerVariables.CODEC.encodeStart(NbtOps.INSTANCE, data).result().orElseGet(CompoundTag::new));
		}

		@Override public PacketType<?> getType() {
			return TYPE;
		}

		<#-- Fabric runs typed client receivers on the client thread -->
		@Environment(EnvType.CLIENT) public static void handleData(PlayerVariablesSyncMessage message, LocalPlayer player, PacketSender responseSender) {
			player.setAttached(PLAYER_VARIABLES, message.data);
		}
	}
	</#if>
}
<#-- @formatter:on -->