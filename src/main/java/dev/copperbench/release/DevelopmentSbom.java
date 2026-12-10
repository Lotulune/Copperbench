/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.release;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.copperbench.ProductIdentity;
import dev.copperbench.platform.RuntimePlatform;

import java.util.List;

/**
 * Development-stage component inventory. This is not a signed CycloneDX
 * production SBOM and does not enumerate every transitive Maven artifact.
 */
public final class DevelopmentSbom {

	public record Component(String name, String version, String type, String license, String path) {
	}

	public static final List<Component> DIRECT = List.of(
			new Component("commons-io", "2.22.0", "library", "Apache-2.0", "license/Apache Commons License.txt"),
			new Component("commons-lang3", "3.21.0", "library", "Apache-2.0", "license/Apache Commons License.txt"),
			new Component("log4j-core", "2.26.1", "library", "Apache-2.0", "license/Apache Log4j License.txt"),
			new Component("freemarker", "2.3.35", "library", "Apache-2.0", "license/FreeMarker License.txt"),
			new Component("gson", "2.15.0", "library", "Apache-2.0", "license/Gson License.txt"),
			new Component("guava", "33.8.0-jre", "library", "Apache-2.0", "license/Guava License.txt"),
			new Component("jgit", "7.8.1.202611041320-r", "library", "BSD-3-Clause", "license/JGit License.txt"),
			new Component("flatlaf", "3.7.2", "library", "Apache-2.0", "license/FlatLaf License.txt"),
			new Component("mcp", "2.0.0", "library", "MIT", "license/"),
			new Component("jackson-core", "3.3.0", "library", "Apache-2.0", "license/Jackson License.txt"),
			new Component("jsonschema-generator", "5.0.0", "library", "Apache-2.0", "license/JSON Schema Generator License.txt"),
			new Component("jna", "5.19.1", "library", "Apache-2.0 / LGPL-2.1", "license/JNA License.txt"));

	private DevelopmentSbom() {
	}

	public static JsonObject toJson() {
		return toJson(RuntimePlatform.current());
	}

	public static JsonObject toJson(RuntimePlatform platform) {
		return inventory(platform, false);
	}

	public static JsonObject toInstalledCandidateJson(RuntimePlatform platform) {
		return inventory(platform, true);
	}

	private static JsonObject inventory(RuntimePlatform platform, boolean installedLayout) {
		JsonObject root = new JsonObject();
		root.addProperty("schemaVersion", "1.0");
		root.addProperty("kind", installedLayout ? "candidate-inventory" : "development-inventory");
		root.addProperty("productId", ProductIdentity.ID);
		root.addProperty("productVersion", ProductIdentity.VERSION);
		JsonArray components = new JsonArray();
		add(components, ProductIdentity.NAME, ProductIdentity.VERSION, "application", "GPL-3.0-only", ".");
		String java25 = installedLayout ? "jdk" : platform.sourceJavaHome(25);
		String java21 = installedLayout ? "jdk21" : platform.sourceJavaHome(21);
		add(components, "JetBrains Runtime JCEF", "25", "runtime", "GPL-2.0-with-classpath-exception",
				java25 == null ? "jdk" : java25);
		add(components, "Bundled JDK 21", "21", "runtime", "GPL-2.0-with-classpath-exception",
				java21 == null ? "jdk21" : java21);
		if (installedLayout) {
			for (String version : dev.copperbench.gradle.GradleDistributionPool.PACKAGED_VERSIONS)
				add(components, "Gradle", version, "build-runtime", "Apache-2.0",
						"gradle-dists/gradle-" + version + "-bin");
		}
		for (var plugin : BundledPluginInventory.FIRST_PARTY)
			add(components, plugin.pluginId(), ProductIdentity.VERSION, "plugin", "GPL-3.0-only",
					"plugins/" + plugin.packageName());
		for (Component component : DIRECT)
			add(components, component.name(), component.version(), component.type(), component.license(),
					component.path());
		root.add("components", components);
		return root;
	}

	private static void add(JsonArray components, String name, String version, String type, String license,
			String path) {
		JsonObject json = new JsonObject();
		json.addProperty("name", name);
		json.addProperty("version", version);
		json.addProperty("type", type);
		json.addProperty("license", license);
		json.addProperty("path", path);
		components.add(json);
	}
}
