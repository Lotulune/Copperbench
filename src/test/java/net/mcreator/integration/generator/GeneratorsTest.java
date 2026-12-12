/*
 * MCreator (https://mcreator.net/)
 * Copyright (C) 2020 Pylo and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package net.mcreator.integration.generator;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import net.mcreator.element.ModElementType;
import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorFlavor;
import net.mcreator.generator.GeneratorUtils;
import net.mcreator.generator.io.JavaWriter;
import net.mcreator.generator.setup.WorkspaceGeneratorSetup;
import net.mcreator.gradle.GradleResultCode;
import net.mcreator.integration.IntegrationTestSetup;
import net.mcreator.integration.TestWorkspaceDataProvider;
import net.mcreator.io.FileIO;
import net.mcreator.plugin.PluginLoader;
import net.mcreator.preferences.PreferencesManager;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.tools.MaterialPackMakerTool;
import net.mcreator.ui.dialogs.tools.WoodPackMakerTool;
import net.mcreator.ui.gradle.GradleConsole;
import net.mcreator.ui.workspace.resources.TextureType;
import net.mcreator.util.TestUtil;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.resources.ExternalTexture;
import org.apache.commons.io.FilenameUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;

import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@ExtendWith(IntegrationTestSetup.class) @TestInstance(TestInstance.Lifecycle.PER_CLASS) public class GeneratorsTest {

	private static final Logger LOG = LogManager.getLogger("Generator Test");
	private static final String PROFILE_PROPERTY = "copperbench.generatorIntegrationProfile";
	private static final String PROFILE_ENVIRONMENT = "MCREATOR_GENERATOR_INTEGRATION_PROFILE";
	private static final Duration SETUP_TIMEOUT = timeout("copperbench.generatorSetupTimeoutMinutes", 10);
	private static final Duration TASK_TIMEOUT = timeout("copperbench.generatorTaskTimeoutMinutes", 20);
	private Boolean previousOffline;

	public @TestFactory Stream<DynamicContainer> testGenerators() {
		GeneratorIntegrationProfile profile = GeneratorIntegrationProfile.current();
		LOG.info("Generator integration profile: {}", profile.id);
		if (profile == GeneratorIntegrationProfile.LOCAL) {
			return Stream.of(DynamicContainer.dynamicContainer("Generator integration profile: local",
					Stream.of(DynamicTest.dynamicTest("External Gradle integration is explicitly disabled", () ->
							assumeTrue(false, "Use -D" + PROFILE_PROPERTY + "=offline or external to run it")))));
		}
		previousOffline = PreferencesManager.PREFERENCES.gradle.offline.get();
		PreferencesManager.PREFERENCES.gradle.offline.set(profile == GeneratorIntegrationProfile.OFFLINE);
		long rgenseed = System.currentTimeMillis();
		Random random = new Random(rgenseed);
		LOG.info("Random number generator seed: {}", rgenseed);

		Set<String> fileNames;
		if (System.getenv("MCREATOR_TEST_GENERATORS") != null) {
			// comma separated to set, use stream oneliner
			fileNames = Arrays.stream(System.getenv("MCREATOR_TEST_GENERATORS").split(","))
					.map(generator -> generator + "/generator.yaml").collect(Collectors.toSet());
		} else {
			fileNames = PluginLoader.INSTANCE.getResources(Pattern.compile("generator\\.yaml"));
		}

		// Sort generators, so they are tested in predictable order
		List<String> fileNamesSorted = fileNames.stream().sorted((a, b) -> {
			String[] ap = a.split("/")[0].split("-");
			String[] bp = b.split("/")[0].split("-");

			if (ap[0].equals(bp[0])) { // same type, sort by version
				return bp[1].compareTo(ap[1]);
			} else { // different status, sort by status
				return bp[0].compareTo(ap[0]);
			}
		}).toList();

		LOG.info("Generators selected for {} profile: {}", profile.id, fileNamesSorted);

		return fileNamesSorted.stream()
				.map(generatorFile -> Generator.GENERATOR_CACHE.get(generatorFile.replace("/generator.yaml", "")))
				.filter(Objects::nonNull).map(generatorConfiguration -> {
					String generator = generatorConfiguration.getGeneratorName();

					List<DynamicTest> tests = new ArrayList<>();

					AtomicReference<Workspace> workspace = new AtomicReference<>();
					AtomicReference<MCreator> mcreator = new AtomicReference<>();

					tests.add(DynamicTest.dynamicTest(generator + " - Workspace setup", () -> {
						LOG.info("[{}] Starting workspace setup (profile={}, timeout={})", generator, profile.id,
								SETUP_TIMEOUT);
						// create temporary directory
						File workspaceDir = Files.createTempDirectory("mcreator_test_workspace").toFile();

						workspace.set(
								TestWorkspaceDataProvider.createTestWorkspace(workspaceDir, generatorConfiguration,
										true, false, random));

						WorkspaceGeneratorSetup.setupWorkspaceBase(workspace.get());

						mcreator.set(MCreator.create(null, workspace.get()));
						GradleResultCode setupResult;
						try {
							setupResult = syncWorkspace(generator, mcreator.get(), profile);
						} catch (UncheckedIOException e) { // the workspace JDK loopback probe failed or timed out
							LOG.warn("[{}] Gradle setup could not start (profile={})", generator, profile.id, e);
							setupResult = null;
						}
						if (setupResult != GradleResultCode.STATUS_OK) {
							// Runner-environment failures (a dependency download, the loopback probe) clear on a
							// second attempt, while a broken build script fails again. Only this sync is retried:
							// it compiles no mod sources, and a timeout is not retried.
							LOG.warn("[{}] Gradle setup ended with {}, retrying once (profile={})", generator,
									setupResult, profile.id);
							setupResult = syncWorkspace(generator, mcreator.get(), profile);
						}
						assertEquals(GradleResultCode.STATUS_OK, setupResult,
								generator + " Gradle MDK setup failed (profile=" + profile.id + ")");
						workspace.get().getGenerator().reloadGradleCaches();

						// Attach a blank file watcher to also test its operation
						workspace.get().getGenerator().getFileWatcher()
								.watchFolder(GeneratorUtils.getResourceRoot(workspace.get(), generatorConfiguration));
						workspace.get().getGenerator().getFileWatcher().addListener(_ -> {
						});
						LOG.info("[{}] Workspace setup completed (profile={})", generator, profile.id);
					}));

					if (generatorConfiguration.getSpecificRoot("vanilla_block_textures_dir") != null) {
						tests.add(DynamicTest.dynamicTest(generator + " - Testing texture references system",
								() -> assertFalse(ExternalTexture.getTexturesOfType(workspace.get(), TextureType.BLOCK)
										.isEmpty())));
					}

					tests.add(DynamicTest.dynamicTest(generator + " - Base generation",
							() -> assertTrue(workspace.get().getGenerator().generateBase())));
					tests.add(DynamicTest.dynamicTest(generator + " - Resource setup tasks",
							() -> workspace.get().getGenerator().runResourceSetupTasks()));

					tests.add(DynamicTest.dynamicTest(generator + " - Preparing and generating sample mod elements",
							() -> TestWorkspaceDataProvider.provideAndGenerateSampleElements(random, workspace.get())));
					tests.add(DynamicTest.dynamicTest(generator + " - Testing mod elements generation", () -> {
						GTModElements.runTest(LOG, generator, random, workspace.get());
						// Fill workspace with sample tags after the elements the tags reference actually exist
						TestWorkspaceDataProvider.fillWorkspaceWithSampleTags(workspace.get());
					}));
					if (MaterialPackMakerTool.isSupported(generatorConfiguration) || WoodPackMakerTool.isSupported(
							generatorConfiguration)) {
						tests.add(DynamicTest.dynamicTest(generator + " - Testing pack maker tools", () -> {
							if (MaterialPackMakerTool.isSupported(generatorConfiguration))
								MaterialPackMakerTool.addMaterialPackToWorkspace(null, mcreator.get(), workspace.get(),
										"Material", "Dust based", Color.red, 1.234);
							if (WoodPackMakerTool.isSupported(generatorConfiguration))
								WoodPackMakerTool.addWoodPackToWorkspace(null, mcreator.get(), workspace.get(), "Wood",
										Color.green, Color.red, 0.123);
						}));
					}

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.PROCEDURE)) {
						tests.add(DynamicTest.dynamicTest(generator + " - Testing procedure triggers",
								() -> GTProcedureTriggers.runTest(LOG, generator, workspace.get())));
						tests.add(DynamicTest.dynamicTest(generator + " - Testing procedure blocks",
								() -> GTProcedureBlocks.runTest(LOG, generator, random, workspace.get())));

						// If we support variables and procedures, also test this combination
						if (generatorConfiguration.getGeneratorStats().hasBaseCoverage("variables")) {
							tests.add(DynamicTest.dynamicTest(generator + " - Testing variables",
									() -> GTVariables.runTest(LOG, generator, random, workspace.get())));
						}
					}

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.BESCRIPT)) {
						tests.add(DynamicTest.dynamicTest(generator + " - Testing script triggers",
								() -> GTScriptTriggers.runTest(LOG, generator, workspace.get())));
						tests.add(DynamicTest.dynamicTest(generator + " - Testing script blocks",
								() -> GTScriptBlocks.runTest(LOG, generator, random, workspace.get())));

						// If we support variables and scripts, also test this combination
						if (generatorConfiguration.getGeneratorStats().hasBaseCoverage("variables")) {
							tests.add(DynamicTest.dynamicTest(generator + " - Testing variables",
									() -> GTBEVariables.runTest(LOG, generator, random, workspace.get())));
						}
					}

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.ADVANCEMENT))
						tests.add(DynamicTest.dynamicTest(generator + " - Testing JSON trigger blocks",
								() -> GTJSONTriggersBlocks.runTest(LOG, generator, random, workspace.get())));

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.COMMAND))
						tests.add(DynamicTest.dynamicTest(generator + " - Testing command argument blocks",
								() -> GTCommandArgBlocks.runTest(LOG, generator, random, workspace.get())));

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.FEATURE))
						tests.add(DynamicTest.dynamicTest(generator + " - Testing feature blocks",
								() -> GTFeatureBlocks.runTest(LOG, generator, random, workspace.get())));

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.ENCHANTMENT))
						tests.add(DynamicTest.dynamicTest(generator + " - Testing enchantment effect blocks",
								() -> GTEnchantmentEffectBlocks.runTest(LOG, generator, random, workspace.get())));

					if (generatorConfiguration.getGeneratorStats().isModElementTypeCovered(ModElementType.LIVINGENTITY))
						tests.add(DynamicTest.dynamicTest(generator + " - Testing AI task blocks",
								() -> GTAITaskBlocks.runTest(LOG, generator, random, workspace.get())));

					tests.add(DynamicTest.dynamicTest(
							generator + " - Re-generating base to include generated mod elements",
							() -> assertTrue(workspace.get().getGenerator().generateBase())));

					// Verify JSON files
					tests.add(DynamicTest.dynamicTest(generator + " - Verifying workspace JSON files",
							() -> verifyGeneratedJSON(workspace.get())));

					if (generatorConfiguration.getGeneratorFlavor().getBaseLanguage()
							== GeneratorFlavor.BaseLanguage.JAVA) {
						tests.add(DynamicTest.dynamicTest(generator + " - Reformatting the code and organising imports",
								() -> {
									try (Stream<Path> entries = Files.walk(
											workspace.get().getGenerator().getSourceRoot().toPath())) {
										JavaWriter.formatAndOrganiseImportsForFiles(workspace.get(),
												entries.filter(Files::isRegularFile).map(Path::toFile)
														.collect(Collectors.toList()), null);
									}
								}));

						// Verify if MinecraftCodeProvider failed to load any code
						tests.add(DynamicTest.dynamicTest(generator + " - Making sure code provider works",
								() -> assertFalse(workspace.get().checkFailingGradleDependenciesAndClear())));

						// Verify Java files
						tests.add(DynamicTest.dynamicTest(generator + " - Testing workspace build with mod elements",
								() -> GTBuild.runTest(LOG, generator, workspace.get(), TASK_TIMEOUT)));

						// We only run server tests if we are not in GitHub Actions (their workers are too slow for this)
						if (generatorConfiguration.getGradleTaskFor("run_server") != null
								&& !TestUtil.isRunningInGitHubActions()) {
							tests.add(DynamicTest.dynamicTest(generator + " - Testing server run",
									() -> GTServerRun.runTest(LOG, generator, workspace.get(), TASK_TIMEOUT)));
						}
					}

					tests.add(DynamicTest.dynamicTest(generator + " - Stop Gradle and close workspace", () -> {
						workspace.get().markDirty();
						workspace.get().close();
						// Keeping the generated sources lets a failed build be inspected file by file.
						if (Boolean.getBoolean("copperbench.workspaceGeneratorKeepWorkspace"))
							LOG.info("[{}] Kept workspace {}", generator, workspace.get().getWorkspaceFolder());
						else
							FileIO.deleteDir(workspace.get().getWorkspaceFolder());
					}));

					LOG.info("[{}] Registered {} reported phases (profile={})", generator, tests.size(), profile.id);
					return DynamicContainer.dynamicContainer("Test generator: " + generator + " [" + profile.id + "]", tests);
				});
	}

	@AfterAll void restoreOfflinePreference() {
		if (previousOffline != null) PreferencesManager.PREFERENCES.gradle.offline.set(previousOffline);
	}

	private static GradleResultCode syncWorkspace(String generator, MCreator mcreator,
			GeneratorIntegrationProfile profile) throws InterruptedException {
		CountDownLatch latch = new CountDownLatch(1);
		AtomicReference<GradleResultCode> result = new AtomicReference<>();
		mcreator.getGradleConsole().exec(GradleConsole.GRADLE_SYNC_TASK, taskResult -> {
			result.set(taskResult);
			latch.countDown();
		});
		if (!latch.await(SETUP_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
			mcreator.getGradleConsole().cancelTask();
			fail(generator + " Gradle setup timed out after " + SETUP_TIMEOUT + " (profile=" + profile.id + ")");
		}
		return result.get();
	}

	private static Duration timeout(String property, long defaultMinutes) {
		long minutes = Long.getLong(property, defaultMinutes);
		if (minutes <= 0) throw new IllegalArgumentException(property + " must be greater than zero");
		return Duration.ofMinutes(minutes);
	}

	private enum GeneratorIntegrationProfile {
		LOCAL("local"), OFFLINE("offline"), EXTERNAL("external");

		private final String id;

		GeneratorIntegrationProfile(String id) {
			this.id = id;
		}

		private static GeneratorIntegrationProfile current() {
			String configured = System.getProperty(PROFILE_PROPERTY);
			if (configured == null || configured.isBlank()) configured = System.getenv(PROFILE_ENVIRONMENT);
			if (configured == null || configured.isBlank()) return LOCAL;
			String requested = configured;
			String normalized = requested.trim().toLowerCase(Locale.ROOT);
			return Arrays.stream(values()).filter(profile -> profile.id.equals(normalized)).findFirst()
					.orElseThrow(() -> new IllegalArgumentException("Unsupported generator integration profile: "
							+ requested + ". Expected local, offline, or external."));
		}
	}

	private void verifyGeneratedJSON(Workspace workspace) throws IOException {
		final Gson gson = new GsonBuilder().setStrictness(Strictness.STRICT).create();

		final Pattern doubleColonPattern = Pattern.compile("\"([^\":]*:){2,}[^\":]*\"");
		// catches invalid tags, but not hex colors
		final Pattern invalidTagPattern = Pattern.compile(
				"\"#(?![0-9A-Fa-f]{6}(?:[0-9A-Fa-f]{2})?\")([a-z0-9/._\\-:]*[^a-z0-9/._\\-:\"]+[a-z0-9/._\\-:]*)*\"");

		try (Stream<Path> entries = Files.walk(new File(workspace.getWorkspaceFolder(), "src/").toPath())) {
			entries.parallel().filter(Files::isRegularFile).map(Path::toFile)
					.filter(file -> FilenameUtils.isExtension(file.getName(), "json")).forEach(file -> {
						String contents = FileIO.readFileToString(file);

						// If png extension is present twice, something is wrong with resource path handling somewhere
						assertFalse(contents.contains(".png.png"));

						// If there is any resource path containing more than one colon, it is invalid
						if (workspace.getGeneratorConfiguration().getGeneratorFlavor()
								!= GeneratorFlavor.ADDON) // addons can use molang in the JSON which breaks this validator
							assertFalse(doubleColonPattern.matcher(contents).find(), "Invalid colon path in: " + file);

						// If there is any resource path that is tag and contains invalid characters, it is invalid
						assertFalse(invalidTagPattern.matcher(contents).find(), "Invalid tag characters in: " + file);
						try {
							gson.fromJson(contents, Object.class); // try to parse JSON
						} catch (Exception e) {
							fail("Invalid JSON in file: " + file);
						}
					});
		}
	}

}
