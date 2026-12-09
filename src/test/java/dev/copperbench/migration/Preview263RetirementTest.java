package dev.copperbench.migration;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.copperbench.core.application.WorkspaceDoctor;
import dev.copperbench.generator.WorkspaceExecutionSnapshot;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.generator.setup.WorkspaceGeneratorSetup;
import net.mcreator.workspace.Workspace;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Workspaces written by the released 26.3 preview (fixtures exported from it, lock and verification files trimmed)
 * opened under the adopted 26.3 generators.
 */
class Preview263RetirementTest {
	private static final Path FIXTURES = Path.of("src/test/resources/dev/copperbench/migration/preview-26.3");

	@BeforeAll static void initialize() throws Exception { McreatorTestRuntime.ensureInitialized(); }

	@ParameterizedTest @ValueSource(strings = { "fabric-26.3", "neoforge-26.3" })
	void openingMovesPreviewGradleFilesAsideAndKeepsEveryElement(String generator, @TempDir Path root) throws Exception {
		FileUtils.copyDirectory(FIXTURES.resolve(generator).toFile(), root.toFile());
		List<String> previewOnly = generator.equals("fabric-26.3")
				? List.of("gradle.lockfile", "gradle/verification-metadata.xml", "gradle/normalize-local-minecraft.gradle")
				: List.of("gradle.lockfile", "gradle/linux.lockfile", "gradle/verification-metadata.xml");
		Map<String, String> hashes = new HashMap<>();
		for (String file : previewOnly) hashes.put(file, WorkspaceExecutionSnapshot.sha256(root.resolve(file)));
		String previewBuild = Files.readString(root.resolve("build.gradle"));
		String code = Files.readString(root.resolve("src/main/java/net/mcreator/preview_fixture/manual_code.java"));
		String helper = Files.readString(root.resolve("src/main/java/net/mcreator/preview_fixture/parts/Helper.java"));

		assertTrue(Preview263Retirement.pending(root, generator));
		assertEquals("PREVIEW_26_3_RETIREMENT_PENDING", doctorFinding(root, generator).get("code").getAsString());

		String retiredAt;
		try (Workspace workspace = Workspace.readFromFS(root.resolve("preview_fixture.mcreator").toFile(), null)) {
			assertEquals(generator, workspace.getGeneratorConfiguration().getGeneratorName());
			assertEquals(List.of("camp_badge", "camp_post", "camp_recipe", "camp_signal", "manual_code"),
					workspace.getModElements().stream().map(e -> e.getName()).sorted().toList());
			workspace.getModElements().forEach(element -> {
				assertNotNull(element.getMetadata("dev.copperbench.values"), element.getName());
				assertNotNull(element.getGeneratableElement(), element.getName());
			});
			assertTrue(workspace.getModElementByName("manual_code").isCodeLocked());
			assertTrue(workspace.isRegenerateRequired());
			assertTrue(WorkspaceGeneratorSetup.shouldSetupBeRan(workspace.getGenerator()));
		}
		assertFalse(Preview263Retirement.pending(root, generator));

		JsonObject report = Preview263Retirement.report(root).orElseThrow();
		retiredAt = report.get("retiredAt").getAsString();
		assertEquals(Preview263Retirement.KIND, report.get("kind").getAsString());
		assertEquals(generator, report.get("generatorId").getAsString());
		assertTrue(report.get("complete").getAsBoolean(), report.toString());
		assertEquals(0, report.getAsJsonArray("unsupported").size(), report.toString());
		assertEquals(5, report.getAsJsonArray("elements").size());
		for (JsonElement element : report.getAsJsonArray("elements"))
			assertFalse(element.getAsJsonObject().get("coverage").getAsString().equals("NONE"), element.toString());

		// Preview-only files leave the build and are kept with their original content.
		assertEquals(previewOnly, paths(report.getAsJsonArray("movedFiles")));
		for (String file : previewOnly) {
			assertFalse(Files.exists(root.resolve(file)), file);
			Path backup = root.resolve(Preview263Retirement.DIRECTORY).resolve("preview-files").resolve(file);
			assertEquals(hashes.get(file), WorkspaceExecutionSnapshot.sha256(backup), file);
		}
		// The adopted template replaced the build file; the preview's copy is kept.
		assertTrue(paths(report.getAsJsonArray("copiedFiles")).contains("build.gradle"));
		assertEquals(previewBuild, Files.readString(
				root.resolve(Preview263Retirement.DIRECTORY).resolve("preview-files/build.gradle")));
		String adoptedBuild = Files.readString(root.resolve("build.gradle"), StandardCharsets.UTF_8);
		assertFalse(adoptedBuild.contains("lockAllConfigurations"), adoptedBuild);
		assertTrue(adoptedBuild.contains(generator.equals("fabric-26.3") ? "net.fabricmc.fabric-loom" : "net.neoforged.moddev"),
				adoptedBuild);
		// The code element's sources are untouched.
		assertEquals(code, Files.readString(root.resolve("src/main/java/net/mcreator/preview_fixture/manual_code.java")));
		assertEquals(helper, Files.readString(root.resolve("src/main/java/net/mcreator/preview_fixture/parts/Helper.java")));

		JsonObject finding = doctorFinding(root, generator);
		assertEquals("PREVIEW_26_3_RETIRED", finding.get("code").getAsString());
		assertEquals("available", finding.get("status").getAsString());

		// A second open leaves the report and the adopted template alone.
		try (Workspace ignored = Workspace.readFromFS(root.resolve("preview_fixture.mcreator").toFile(), null)) {
			assertEquals(retiredAt, Preview263Retirement.report(root).orElseThrow().get("retiredAt").getAsString());
		}
	}

	@ParameterizedTest @ValueSource(strings = { "fabric-26.3", "neoforge-26.3" })
	void onlyThePreviewTemplateCountsAsPending(String generator, @TempDir Path root) throws Exception {
		Files.writeString(root.resolve("build.gradle"), "plugins { id 'java' }\n");
		assertFalse(Preview263Retirement.pending(root, generator));
		Files.writeString(root.resolve("build.gradle"), "dependencyLocking { lockAllConfigurations() }\n");
		assertTrue(Preview263Retirement.pending(root, generator));
		assertFalse(Preview263Retirement.pending(root, "fabric-26.2"));
		assertFalse(Preview263Retirement.pending(root, null));
	}

	private static List<String> paths(JsonArray files) {
		return StreamSupport.stream(files.spliterator(), false).map(file -> file.getAsJsonObject().get("path").getAsString())
				.toList();
	}

	private static JsonObject doctorFinding(Path root, String generator) {
		JsonArray findings = WorkspaceDoctor.inspect(root, generator, JsonObject::new).getAsJsonArray("findings");
		return StreamSupport.stream(findings.spliterator(), false).map(JsonElement::getAsJsonObject)
				.filter(finding -> finding.get("id").getAsString().equals("preview_retirement")).findFirst().orElseThrow();
	}
}
