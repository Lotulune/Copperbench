<#include "../mcitems.ftl">
{
  "parent": "minecraft:recipes/root",
  "criteria": {
    "has_the_recipe": {
      "conditions": {
        "recipe": "${data.getNamespace()}:${data.getName()}"
      },
      "trigger": "minecraft:recipe_unlocked"
    },
    <#list data.unlockingItems as item>
    "has_ingredient_${item?index}": {
      "conditions": {
        "items": [
          {
            <#-- Minecraft 1.20.1 item predicates list item ids in "items" and take a single tag in "tag" -->
            <#assign itemName = mappedMCItemToRegistryName(item, true)>
            <#if itemName?starts_with("#")>
            "tag": "${itemName?remove_beginning("#")}"
            <#else>
            "items": ["${itemName}"]
            </#if>
          }
        ]
      },
      "trigger": "minecraft:inventory_changed"
    }<#sep>,
    </#list>
  },
  "requirements": [
    [
      "has_the_recipe",
      <#list data.unlockingItems as item>
      "has_ingredient_${item?index}"<#sep>,
      </#list>
    ]
  ],
  "rewards": {
    "recipes": [
      "${data.getNamespace()}:${data.getName()}"
    ]
  }
}
