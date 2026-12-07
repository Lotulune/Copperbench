if (${input$entity} instanceof LivingEntity _entity) {
	_entity.getAttribute(${generator.map(field$attribute, "attributes")}).removeModifier(UUID.nameUUIDFromBytes("${modid}:${field$name?lower_case}".getBytes(StandardCharsets.UTF_8)));
}