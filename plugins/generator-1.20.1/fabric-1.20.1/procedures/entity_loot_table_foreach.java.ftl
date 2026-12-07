<#include "mcelements.ftl">
<#-- @formatter:off -->
<#-- Minecraft 1.20.1 rejects loot parameters outside the chosen set, so this uses the vanilla entity set -->
if (${input$entity} instanceof LivingEntity _entLootTbl && !_entLootTbl.level().isClientSide() && _entLootTbl.getServer() != null) {
	DamageSource _dsLootTbl = _entLootTbl.getLastDamageSource();
	if (_dsLootTbl == null) _dsLootTbl = _entLootTbl.damageSources().generic();
	for (ItemStack itemstackiterator : _entLootTbl.getServer().getLootData().getLootTable(${toResourceLocation(input$location)})
			.getRandomItems(new LootParams.Builder((ServerLevel) _entLootTbl.level())
					.withParameter(LootContextParams.THIS_ENTITY, _entLootTbl)
					.withOptionalParameter(LootContextParams.LAST_DAMAGE_PLAYER, _entLootTbl.getLastHurtByMob() instanceof Player _player ?  _player : null)
					.withParameter(LootContextParams.DAMAGE_SOURCE, _dsLootTbl)
					.withOptionalParameter(LootContextParams.KILLER_ENTITY, _dsLootTbl.getEntity())
					.withOptionalParameter(LootContextParams.DIRECT_KILLER_ENTITY, _dsLootTbl.getDirectEntity())
					.withParameter(LootContextParams.ORIGIN, _entLootTbl.position())
					.withLuck(_entLootTbl instanceof Player _player ? _player.getLuck() : 0)
					.create(LootContextParamSets.ENTITY))) {
		${statement$foreach}
	}
}
<#-- @formatter:on -->