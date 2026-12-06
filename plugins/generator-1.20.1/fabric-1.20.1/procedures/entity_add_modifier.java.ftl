<#assign attr = generator.map(field$attribute, "attributes")>
<#assign operations = {"ADD_VALUE": "ADDITION", "ADD_MULTIPLIED_BASE": "MULTIPLY_BASE", "ADD_MULTIPLIED_TOTAL": "MULTIPLY_TOTAL"}>
<#-- Minecraft 1.20.1 identifies attribute modifiers by UUID, so the UUID is derived from the modifier name -->
if (${input$entity} instanceof LivingEntity _entity) {
	AttributeModifier modifier = new AttributeModifier(UUID.nameUUIDFromBytes("${modid}:${field$name?lower_case}".getBytes(StandardCharsets.UTF_8)), "${modid}:${field$name?lower_case}", ${input$value}, AttributeModifier.Operation.${operations[field$operation]!field$operation});
	if (!_entity.getAttribute(${attr}).hasModifier(modifier)) {
		<#if field$permanent == "TRUE">
			_entity.getAttribute(${attr}).addPermanentModifier(modifier);
		<#else>
			_entity.getAttribute(${attr}).addTransientModifier(modifier);
		</#if>
	}
}