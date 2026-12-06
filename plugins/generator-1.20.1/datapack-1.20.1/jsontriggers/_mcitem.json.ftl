<#include "mcitems.ftl">
<#-- Minecraft 1.20.1 item predicates list item ids in "items" and take a single tag in "tag" -->
<#assign itemName = mappedMCItemToRegistryName(item, true)>
<#if itemName?starts_with("#")>
"tag": "${itemName?remove_beginning("#")}"
<#else>
"items": ["${itemName}"]
</#if>