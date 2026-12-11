private static ItemStack getItemStackSmeltingResult(LevelAccessor level, ItemStack input) {
	if (level instanceof Level _level) {
		return _level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SimpleContainer(input), _level)
				.map(recipe -> recipe.getResultItem(_level.registryAccess()).copy()).orElse(ItemStack.EMPTY);
	}
	return ItemStack.EMPTY;
}