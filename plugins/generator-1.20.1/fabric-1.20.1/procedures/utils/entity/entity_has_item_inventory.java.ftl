private static boolean hasEntityInInventory(Entity entity, ItemStack itemstack) {
	if (entity instanceof Player player) {
		for (List<ItemStack> compartment : List.of(player.getInventory().items, player.getInventory().armor, player.getInventory().offhand)) {
			for (ItemStack stack : compartment) {
				if (!stack.isEmpty() && ItemStack.isSameItem(stack, itemstack))
					return true;
			}
		}
	}
	return false;
}