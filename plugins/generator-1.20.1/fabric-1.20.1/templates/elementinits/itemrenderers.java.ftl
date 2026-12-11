<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2012-2020, Pylo
 # Copyright (C) 2020-2025, Pylo, opensource contributors
 # Copyright (C) 2020-2025, Goldorion, opensource contributors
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

/*
 *	MCreator note: This file will be REGENERATED on each build.
 */

package ${package}.init;

@Environment(EnvType.CLIENT) public class ${JavaModName}ItemRenderers {

	public static void clientLoad() {
		<#list items?filter(e -> e.hasCustomJAVAModel() || e.getModels()?filter(a -> a.hasCustomJAVAModel())?has_content) as item>
			BuiltinItemRendererRegistry.INSTANCE.register(${JavaModName}Items.${item.getModElement().getRegistryNameUpper()}, new BuiltinItemRendererRegistry.DynamicItemRenderer() {
				private ${item.getModElement().getName()}ItemRenderer renderer;

				@Override public void render(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
					if (renderer == null)
						renderer = new ${item.getModElement().getName()}ItemRenderer(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
					renderer.renderByItem(stack, displayContext, poseStack, bufferSource, packedLight, packedOverlay);
				}
			});
		</#list>
	}
}
<#-- @formatter:on -->