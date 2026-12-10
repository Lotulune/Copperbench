/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.gradle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GradleDistributionPoolTest {

	@Test void hashesTheOfficialGradle97UrlTheSameWayAsTheWrapper() {
		assertEquals("d4tj7w02tcgubx9zk9hbippn6", GradleDistributionPool.hashDistributionUrl(
				"https://services.gradle.org/distributions/gradle-9.7.0-bin.zip"));
		assertEquals("4ticwg1pgcbps2hj28r8so764", GradleDistributionPool.hashDistributionUrl(
				"https://services.gradle.org/distributions/gradle-9.6.1-bin.zip"));
		assertEquals("6lo5v7m69k2fyj2mb4v455sou", GradleDistributionPool.hashDistributionUrl(
				"https://mirrors.huaweicloud.com/gradle/gradle-9.7.0-bin.zip"));
	}

	@Test void unescapesWrapperPropertyUrls() {
		assertEquals("https://services.gradle.org/distributions/gradle-9.7.0-bin.zip",
				GradleDistributionPool.unescapeDistributionUrl(
						"https\\://services.gradle.org/distributions/gradle-9.7.0-bin.zip"));
	}

	@Test void copiesAReadyInstallIntoTheUrlHashFolder(@TempDir Path temp) throws Exception {
		Path gradleHome = temp.resolve("gradle-home");
		Path ready = gradleHome.resolve("wrapper/dists/gradle-9.7.0-bin/already-there");
		Path bat = ready.resolve("gradle-9.7.0/bin/gradle.bat");
		Files.createDirectories(bat.getParent());
		Files.writeString(bat, "@echo off\n", StandardCharsets.UTF_8);
		Files.createFile(ready.resolve("gradle-9.7.0-bin.zip.ok"));

		Path workspace = temp.resolve("workspace");
		Path wrapper = workspace.resolve("gradle/wrapper/gradle-wrapper.properties");
		Files.createDirectories(wrapper.getParent());
		Files.writeString(wrapper, """
				distributionBase=GRADLE_USER_HOME
				distributionUrl=https\\://mirrors.huaweicloud.com/gradle/gradle-9.7.0-bin.zip
				""", StandardCharsets.UTF_8);

		assertTrue(GradleDistributionPool.seedForWorkspace(workspace, gradleHome, List.of()));
		String hash = GradleDistributionPool.hashDistributionUrl(
				"https://mirrors.huaweicloud.com/gradle/gradle-9.7.0-bin.zip");
		Path seeded = gradleHome.resolve("wrapper/dists/gradle-9.7.0-bin").resolve(hash);
		assertTrue(GradleDistributionPool.isReadyInstall(seeded, "9.7.0"));
		assertTrue(Files.isRegularFile(seeded.resolve("gradle-9.7.0-bin.zip.ok")));
		assertFalse(GradleDistributionPool.seedForWorkspace(workspace, gradleHome, List.of()));
	}

	@Test void doesNothingWhenNoInstallExists(@TempDir Path temp) throws Exception {
		Path workspace = temp.resolve("workspace");
		Path wrapper = workspace.resolve("gradle/wrapper/gradle-wrapper.properties");
		Files.createDirectories(wrapper.getParent());
		Files.writeString(wrapper, "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.7.0-bin.zip\n",
				StandardCharsets.UTF_8);
		assertFalse(GradleDistributionPool.seedForWorkspace(workspace, temp.resolve("empty-home"), List.of()));
		assertTrue(GradleDistributionPool.findReadyInstall("9.7.0", temp.resolve("empty-home"), List.of()).isEmpty());
	}

	@Test void seedsThe263DistributionBeforeAnyWorkspaceExists(@TempDir Path temp) throws Exception {
		Path launcher = temp.resolve("gradle-dists/gradle-9.6.0-bin/bundled/gradle-9.6.0/bin/gradle");
		Files.createDirectories(launcher.getParent());
		Files.writeString(launcher, "#!/usr/bin/env sh\n", StandardCharsets.UTF_8);
		Path gradleHome = temp.resolve("gradle-home");
		assertEquals(1, GradleDistributionPool.seedPackagedDistributions(gradleHome,
				List.of(temp.resolve("gradle-dists")), false));
		assertTrue(GradleDistributionPool.isReadyInstall(gradleHome.resolve("wrapper/dists/gradle-9.6.0-bin")
				.resolve(GradleDistributionPool.hashDistributionUrl(GradleDistributionPool.officialDistributionUrl("9.6.0"))),
				"9.6.0"));
	}

	@Test void seedsOfficialAndChinaHashesFromPackagedGradleDists(@TempDir Path temp) throws Exception {
		Path packaged = temp.resolve("gradle-dists/gradle-9.7.0-bin/bundled");
		Path launcher = packaged.resolve("gradle-9.7.0/bin/gradle");
		Files.createDirectories(launcher.getParent());
		Files.writeString(launcher, "#!/usr/bin/env sh\n", StandardCharsets.UTF_8);
		Path gradleHome = temp.resolve("gradle-home");
		assertEquals(2, GradleDistributionPool.seedPackagedDistributions(gradleHome, List.of(temp.resolve("gradle-dists")),
				true));
		assertTrue(GradleDistributionPool.isReadyInstall(gradleHome.resolve("wrapper/dists/gradle-9.7.0-bin")
				.resolve(GradleDistributionPool.hashDistributionUrl(GradleDistributionPool.officialDistributionUrl("9.7.0"))),
				"9.7.0"));
		assertTrue(GradleDistributionPool.isReadyInstall(gradleHome.resolve("wrapper/dists/gradle-9.7.0-bin")
				.resolve(GradleDistributionPool.hashDistributionUrl(GradleDistributionPool.chinaDistributionUrl("9.7.0"))),
				"9.7.0"));
		assertEquals(0, GradleDistributionPool.seedPackagedDistributions(gradleHome, List.of(temp.resolve("gradle-dists")),
				true));
	}

	/** A workspace base whose Gradle version is not packaged makes an installed product download it on first build. */
	@Test void packagesTheGradleVersionOfEveryBundledWorkspaceBase() throws Exception {
		TreeSet<String> used = new TreeSet<>();
		try (Stream<Path> files = Files.walk(Path.of("plugins"))) {
			for (Path file : files.filter(path -> path.endsWith(Path.of("gradle", "wrapper", "gradle-wrapper.properties")))
					.toList()) {
				String url = Files.readAllLines(file, StandardCharsets.UTF_8).stream()
						.filter(line -> line.startsWith("distributionUrl=")).findFirst().orElseThrow();
				used.add(GradleDistributionPool.versionFromUrl(url).orElseThrow());
			}
		}
		assertTrue(used.contains("9.8.2") && used.contains("9.7.1"), used.toString());
		String windows = Files.readString(Path.of("platform/windows/windows.gradle"));
		String linux = Files.readString(Path.of("platform/linux/linux.gradle"));
		for (String version : used) {
			assertTrue(GradleDistributionPool.PACKAGED_VERSIONS.contains(version), version + " is not packaged");
			assertTrue(windows.contains("'gradle-" + version + "-bin'"), version + " missing from the Windows package");
			assertTrue(linux.contains("'" + version + "'"), version + " missing from the Linux package");
		}
	}

}
