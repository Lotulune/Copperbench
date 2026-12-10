package dev.copperbench.generator.fabric;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The bundled Goldorion Fabric 26.3 generator must equal its import record except for the local changes listed in
 * {@code local-changes.json}, so every divergence from upstream stays recorded (ADR-0012).
 */
class GoldorionFabric263ImportRecordTest {

	private static final Path RECORD = Path.of("evidence/maintenance/2026-12-08/fabric-26.3-import");
	private static final Path PLUGIN = Path.of("plugins/generator-fabric-26.3");

	@Test void bundledPluginMatchesTheImportRecordExceptRecordedLocalChanges() throws Exception {
		JsonObject imported = read(RECORD.resolve("source-verification.json")).getAsJsonObject("files");
		Map<String, String> expected = new TreeMap<>();
		imported.entrySet().forEach(entry -> expected.put(entry.getKey(), entry.getValue().getAsString()));

		Set<String> recordedPaths = new TreeSet<>();
		for (JsonElement element : read(RECORD.resolve("local-changes.json")).getAsJsonArray("changes")) {
			JsonObject change = element.getAsJsonObject();
			String path = change.get("path").getAsString();
			assertEquals(expected.get(path), change.get("upstreamSha256").getAsString(), path + " upstream hash");
			String local = change.has("renamedTo") ? change.get("renamedTo").getAsString() : path;
			assertEquals(change.get("localSha256").getAsString(), sha256(PLUGIN.resolve(local)), local + " local hash");
			assertFalse(change.get("reason").getAsString().isBlank(), path + " reason");
			expected.remove(path);
			recordedPaths.add(local);
		}

		Map<String, String> bundled = new TreeMap<>();
		try (Stream<Path> files = Files.walk(PLUGIN)) {
			for (Path file : files.filter(Files::isRegularFile).toList())
				bundled.put(PLUGIN.relativize(file).toString().replace('\\', '/'), sha256(file));
		}
		recordedPaths.forEach(bundled::remove);
		assertEquals(expected, bundled, "unrecorded difference from the Goldorion import");
	}

	private static JsonObject read(Path path) throws IOException {
		String text = Files.readString(path, StandardCharsets.UTF_8);
		return JsonParser.parseString(text.startsWith("\uFEFF") ? text.substring(1) : text).getAsJsonObject();
	}

	private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
	}
}
