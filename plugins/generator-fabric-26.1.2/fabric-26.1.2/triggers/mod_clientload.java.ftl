public ${name}Procedure() {
	<#-- Every trigger is created in common init, so client-only Fabric API classes must not load on dedicated servers -->
	if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
		ClientLifecycleEvents.CLIENT_STARTED.register((client) -> {
			execute();
		});
	}
}