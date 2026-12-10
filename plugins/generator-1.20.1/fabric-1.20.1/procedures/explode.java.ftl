<#-- Minecraft 1.20.1 has no TRIGGER interaction (wind charges); the closest one breaks no blocks -->
if (world instanceof Level _level && !_level.isClientSide())
	_level.explode(null, ${input$x}, ${input$y}, ${input$z}, ${opt.toFloat(input$power)}, Level.ExplosionInteraction.${(field$mode == "TRIGGER")?then("NONE", field$mode)});