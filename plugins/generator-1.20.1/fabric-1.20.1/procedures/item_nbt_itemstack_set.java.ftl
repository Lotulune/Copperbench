<#include "mcitems.ftl">
{
	final String _tagName = ${input$tagName};
	final ItemStack _tagValue = ${mappedMCItemToItemStackCode(input$tagValue, 1)};
	${mappedMCItemToItemStackCode(input$item, 1)}.getOrCreateTag().put(_tagName, _tagValue.save(new CompoundTag()));
}