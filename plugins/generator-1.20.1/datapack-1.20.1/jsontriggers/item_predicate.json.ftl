<#-- Minecraft 1.20.1 item predicates have no data component predicates, so only the item and count are kept -->
${input$item}
<#if field$min?number gt 1 || field$max?number lt 99>
,"count": {
  "min": ${field$min},
  "max": ${field$max}
}</#if>