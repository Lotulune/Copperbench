<@addTemplate file="utils/projectiles/arrow.java.ftl"/>
<#if (input$knockback == "/*@int*/0") && (input$piercing == "/*@int*/0")>
	initArrowProjectile(new ${generator.map(field$projectile, "projectiles", 0)}(${generator.map(field$projectile, "projectiles", 1)}, projectileLevel),
		${input$shooter}, ${opt.toFloat(input$damage)}, ${field$projectile?starts_with("CUSTOM:")}, ${field$fire == "TRUE"}, ${field$particles == "TRUE"},
		AbstractArrow.Pickup.${field$pickup})
<#else>
	<@addTemplate file="utils/projectiles/arrow_weapon.java.ftl"/>
	setArrowWeaponProperties(initArrowProjectile(new ${generator.map(field$projectile, "projectiles", 0)}(${generator.map(field$projectile, "projectiles", 1)}, projectileLevel),
		${input$shooter}, ${opt.toFloat(input$damage)}, ${field$projectile?starts_with("CUSTOM:")}, ${field$fire == "TRUE"}, ${field$particles == "TRUE"},
		AbstractArrow.Pickup.${field$pickup}), ${opt.toInt(input$knockback)}, (byte) ${opt.toInt(input$piercing)})
</#if>