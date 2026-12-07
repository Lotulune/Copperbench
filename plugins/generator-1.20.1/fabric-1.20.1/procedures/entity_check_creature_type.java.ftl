<#-- Minecraft 1.20.1 still groups creatures by MobType -->
<#if field$type == "UNDEAD">
(${input$entity} instanceof LivingEntity _livEnt${cbi} && _livEnt${cbi}.getMobType() == MobType.UNDEAD)
<#elseif field$type == "ARTHROPOD">
(${input$entity} instanceof LivingEntity _livEnt${cbi} && _livEnt${cbi}.getMobType() == MobType.ARTHROPOD)
<#elseif field$type == "ILLAGER">
(${input$entity} instanceof LivingEntity _livEnt${cbi} && _livEnt${cbi}.getMobType() == MobType.ILLAGER)
<#elseif field$type == "WATER">
(${input$entity} instanceof LivingEntity _livEnt${cbi} && _livEnt${cbi}.getMobType() == MobType.WATER)
<#else>
(${input$entity} instanceof LivingEntity _livEnt${cbi} && _livEnt${cbi}.getMobType() == MobType.UNDEFINED)
</#if>