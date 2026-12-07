<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2020-2023, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU Lesser General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.

 # Fabric-Generator-MCreator is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 # GNU Lesser General Public License for more details.
 #
 # You should have received a copy of the GNU Lesser General Public License
 # along with Fabric-Generator-MCreator.  If not, see <https://www.gnu.org/licenses/>.
-->

<#-- @formatter:off -->
/*
*	MCreator note:
*
*	If you lock base mod element files, you can edit this file and the proxy files
*	and they won't get overwritten. If you change your mod package or modid, you
*	need to apply these changes to this file MANUALLY.
*
*
*	If you do not lock base mod element files in Workspace settings, this file
*	will be REGENERATED on each build.
*
*/

package ${package};
import net.fabricmc.api.Environment;

@Environment(EnvType.CLIENT) public class ${JavaModName}Client implements ClientModInitializer {

	@Override
	public void onInitializeClient(){
		<#if w.hasElementsOfType("keybind")>${JavaModName}KeyMappings.load();</#if>
		<#if w.hasElementsOfType("particle")>${JavaModName}ParticleTypes.clientLoad();</#if>
		<#if w.hasElementsOfType("overlay")>${JavaModName}Overlays.load();</#if>
		<#if w.hasElementsOfBaseType("block")>${JavaModName}Blocks.clientLoad();</#if>
		<#list w.getGElementsOfType("block")?filter(e -> e.renderType() == 4) as block>${block.getModElement().getName()}Renderer.clientLoad();</#list>
		<#if w.getGElementsOfType("tool")?filter(e -> e.toolType == "Shield")?size != 0>${JavaModName}Items.clientLoad();</#if>
		<#if w.getGElementsOfType("item")?filter(e -> e.customProperties?has_content)?size != 0>${JavaModName}ItemProperties.clientLoad();</#if>
		<#if w.getGElementsOfType("item")?filter(e -> e.getModels()?filter(a -> a.hasCustomJAVAModel())?has_content || e.hasCustomJAVAModel())?size != 0>${JavaModName}ItemRenderers.clientLoad();</#if>
		<#if w.hasElementsOfType("gui")>${JavaModName}Screens.load();</#if>
		<#if w.hasElementsOfType("gui")>${JavaModName}Menus.clientLoad();</#if>
		<#if w.hasJavaModels() || w.hasElementsOfType("specialentity")>${JavaModName}Models.clientLoad();</#if>
		<#if w.hasElementsOfBaseType("entity")>${JavaModName}EntityRenderers.load();</#if>
		<#if w.hasVariablesOfScope("GLOBAL_WORLD") || w.hasVariablesOfScope("GLOBAL_MAP")>
		ClientPlayNetworking.registerGlobalReceiver(${JavaModName}Variables.SavedDataSyncMessage.TYPE, ${JavaModName}Variables.SavedDataSyncMessage::handleData);
		</#if>
		<#if w.hasVariablesOfScope("PLAYER_LIFETIME") || w.hasVariablesOfScope("PLAYER_PERSISTENT")>
		ClientPlayNetworking.registerGlobalReceiver(${JavaModName}Variables.PlayerVariablesSyncMessage.TYPE, ${JavaModName}Variables.PlayerVariablesSyncMessage::handleData);
		</#if>
	}
}

<#-- @formatter:on -->
