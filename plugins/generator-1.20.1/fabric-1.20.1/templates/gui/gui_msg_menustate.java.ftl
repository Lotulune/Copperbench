<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2012-2020, Pylo
 # Copyright (C) 2020-2026, Pylo, opensource contributors
 # Copyright (C) 2020-2026, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.
 #
 # Fabric-Generator-MCreator is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 # GNU General Public License for more details.
 #
 # You should have received a copy of the GNU General Public License
 # along with Fabric-Generator-MCreator. If not, see <https://www.gnu.org/licenses/>.
-->

<#-- @formatter:off -->
package ${package}.network;

import ${package}.${JavaModName};

<#-- Minecraft 1.20.1 has no custom payload records, so the message uses the Fabric API packet type -->
public record MenuStateUpdateMessage(int elementType, String name, Object elementState) implements FabricPacket {

	public static final PacketType<MenuStateUpdateMessage> TYPE = PacketType.create(new ResourceLocation(${JavaModName}.MODID, "menustate_update"), MenuStateUpdateMessage::read);

	@Override public void write(FriendlyByteBuf buffer) {
		buffer.writeInt(elementType);
		buffer.writeUtf(name);
		if (elementType == 0) {
			buffer.writeUtf((String) elementState);
		} else if (elementType == 1) {
			buffer.writeBoolean((boolean) elementState);
		} else if (elementType == 2 && elementState instanceof Number n) {
			buffer.writeDouble(n.doubleValue());
		}
	}

	public static MenuStateUpdateMessage read(FriendlyByteBuf buffer) {
		int elementType = buffer.readInt();
		String name = buffer.readUtf();
		Object elementState = null;
		if (elementType == 0) {
			elementState = buffer.readUtf();
		} else if (elementType == 1) {
			elementState = buffer.readBoolean();
		} else if (elementType == 2) {
			elementState = buffer.readDouble();
		}
		return new MenuStateUpdateMessage(elementType, name, elementState);
	}

	@Override public PacketType<?> getType() {
		return TYPE;
	}

	public static void handleMenuState(MenuStateUpdateMessage message, ServerPlayer player, PacketSender responseSender) {
		<#-- Security measure to prevent accepting too big strings -->
		if (message.name.length() > 256 || message.elementState instanceof String string && string.length() > 8192)
			return;

		<#-- Fabric API runs this handler on the server thread, which has no client classes on a dedicated server -->
		if (player.containerMenu instanceof ${JavaModName}Menus.MenuAccessor menu)
			menu.getMenuState().put(message.elementType + ":" + message.name, message.elementState);
	}

	@Environment(EnvType.CLIENT)
	public static void handleClientMenuState(MenuStateUpdateMessage message, LocalPlayer player, PacketSender responseSender) {
		<#-- Security measure to prevent accepting too big strings -->
		if (message.name.length() > 256 || message.elementState instanceof String string && string.length() > 8192)
			return;

		if (player.containerMenu instanceof ${JavaModName}Menus.MenuAccessor menu) {
			menu.getMenuState().put(message.elementType + ":" + message.name, message.elementState);
			if (Minecraft.getInstance().screen instanceof ${JavaModName}Screens.FabricScreenAccessor accessor)
				accessor.updateMenuState(message.elementType, message.name, message.elementState);
		}
	}
}
<#-- @formatter:on -->