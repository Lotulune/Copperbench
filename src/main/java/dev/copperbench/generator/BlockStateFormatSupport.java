package dev.copperbench.generator;

import net.mcreator.element.GeneratableElement;
import net.mcreator.element.ModElementType;
import net.mcreator.element.types.Block;
import net.mcreator.generator.GeneratorConfiguration;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * Tells whether a generator's block templates implement the multipart block state format added by MCreator 2026.3.
 *
 * <p>Generators synchronized from upstream support it. Block templates that Copperbench keeps for older tracks
 * predate it and declare {@code multipart_block_states: false} in their block definition. Under ADR-0019 decision 3
 * those templates are not extended, so the format is gated instead.</p>
 */
public final class BlockStateFormatSupport {

	/** Block definition key; {@code false} marks block templates without multipart block states. */
	public static final String MULTIPART_KEY = "multipart_block_states";

	/** Diagnostic code for a block that uses a block state format its generator cannot generate. */
	public static final String UNSUPPORTED_CODE = "BLOCK_STATE_FORMAT_UNSUPPORTED";

	private BlockStateFormatSupport() {
	}

	/**
	 * @param configuration generator to check
	 * @return whether the generator has block templates and they implement multipart block states
	 */
	public static boolean multipartSupported(GeneratorConfiguration configuration) {
		Map<?, ?> definition = configuration.getDefinitionsProvider().getModElementDefinition(ModElementType.BLOCK);
		// definitions are loaded with the failsafe schema, so the value is the string "false"
		return definition != null && !"false".equals(String.valueOf(definition.get(MULTIPART_KEY)).trim());
	}

	/**
	 * @param element       element about to be generated
	 * @param configuration generator that would generate it
	 * @return a message explaining why the element cannot be generated, or {@code null} when its block state format
	 * is supported or it is not a block
	 */
	@Nullable public static String unsupportedFormat(GeneratableElement element, GeneratorConfiguration configuration) {
		if (!(element instanceof Block block) || !block.multipartModel || multipartSupported(configuration))
			return null;
		String subject = element.getModElement() == null ? "This block" : "Block " + element.getModElement().getName();
		return subject + " uses multipart block states, which the "
				+ configuration.getGeneratorName() + " block templates do not support. "
				+ "Switch the block to the variants format, or use a generator that supports multipart block states.";
	}
}
