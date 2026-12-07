<#include "mcitems.ftl">
/*@ItemStack*/(EnchantmentHelper.enchantItem(world.getRandom(), ${mappedMCItemToItemStackCode(input$item, 1)}, ${opt.toInt(input$levels)}, ${input$treasure}))