<#--
 # This file is part of Fabric-Generator-MCreator.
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
<#compress>
package ${package}.mixin;

<#-- Copperbench: vanilla bootstrap loads MonsterRoomFeature before mod initialization, so a <clinit> hook
     registered the mod's entity types before their attributes ("Entity ... has no attributes"). The mobs are
     added when a dungeon picks one, after the mod has registered its entities and their attributes. -->
@Mixin(MonsterRoomFeature.class)
public abstract class MonsterRoomFeatureMixin {

	@ModifyExpressionValue(method = "randomEntityId", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/feature/MonsterRoomFeature;MOBS:[Lnet/minecraft/world/entity/EntityType;"))
	private EntityType<?>[] injectCustomEntity(EntityType<?>[] mobs) {
		List<EntityType<?>> entities = new ArrayList<>(Arrays.asList(mobs));
        <#list entities as entity>
        <#if entity.getModElement().getTypeString() == "livingentity" && entity.spawnInDungeons>
        entities.add(${JavaModName}Entities.${entity.getModElement().getRegistryNameUpper()});
        </#if>
        </#list>
		return entities.toArray(new EntityType[0]);
	}
}
</#compress>
<#-- @formatter:on -->