<#-- Minecraft 1.20.1 arrows store knockback and piercing themselves instead of reading them from a weapon stack -->
private static AbstractArrow setArrowWeaponProperties(AbstractArrow entityToSpawn, int knockback, byte piercing) {
	if (knockback > 0)
		entityToSpawn.setKnockback(knockback);
	if (piercing > 0)
		entityToSpawn.setPierceLevel(piercing);
	return entityToSpawn;
}