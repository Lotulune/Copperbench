<#include "mcitems.ftl">
{
	ItemStack _stackRemEnch = ${mappedMCItemToItemStackCode(input$item, 1)};
	Map<Enchantment, Integer> _enchRemEnch = EnchantmentHelper.getEnchantments(_stackRemEnch);
	if (_enchRemEnch.remove(${generator.map(field$enhancement, "enchantments")}) != null)
		EnchantmentHelper.setEnchantments(_enchRemEnch, _stackRemEnch);
}