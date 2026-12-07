<#include "mcitems.ftl">
<#-- Minecraft 1.20.1 items keep custom data in one NBT tag, so both modes merge that tag -->
{
	CompoundTag _nbtCopy = ${mappedMCItemToItemStackCode(input$a, 1)}.getTag();
	if (_nbtCopy != null)
		${mappedMCItemToItemStackCode(input$b, 1)}.getOrCreateTag().merge(_nbtCopy.copy());
}