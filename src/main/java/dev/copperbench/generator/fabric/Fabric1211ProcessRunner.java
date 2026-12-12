/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.generator.fabric;
import dev.copperbench.generator.GradleProcessRunner;
import dev.copperbench.platform.OwnedProcessTree;
import dev.copperbench.platform.RuntimePlatform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** External Gradle/Minecraft process boundary for Fabric workspace tasks. */
@FunctionalInterface public interface Fabric1211ProcessRunner {

	ProcessResult run(Path workspaceRoot, List<String> arguments, Duration timeout, Consumer<String> output)
			throws Exception;

	static Fabric1211ProcessRunner system() {
		return system("COPPERBENCH_STAGE3_READY");
	}

	static Fabric1211ProcessRunner system(String readinessMarker) {
		return new SystemProcessRunner(readinessMarker, Path.of("."), null, () -> true);
	}

	static Fabric1211ProcessRunner system(String readinessMarker, Path javaHome) {
		return new SystemProcessRunner(readinessMarker, Path.of("."), () -> javaHome, () -> true);
	}

	static Fabric1211ProcessRunner system(String readinessMarker, Supplier<Path> javaHome) {
		return new SystemProcessRunner(readinessMarker, Path.of("."), javaHome, () -> true);
	}

	/**
	 * Product runner whose Gradle toolchain resolution also sees the JDKs bundled under {@code distributionRoot},
	 * independent of the process working directory.
	 */
	static Fabric1211ProcessRunner system(String readinessMarker, Path distributionRoot, Supplier<Path> javaHome) {
		return new SystemProcessRunner(readinessMarker, distributionRoot, javaHome, () -> true);
	}

	/**
	 * Like {@link #system(String, Supplier)}; while {@code productGradleHome} is false the process keeps the
	 * environment's own Gradle user home instead of the product's, and with it the product's mirror settings.
	 */
	static Fabric1211ProcessRunner system(String readinessMarker, Supplier<Path> javaHome,
			java.util.function.BooleanSupplier productGradleHome) {
		return new SystemProcessRunner(readinessMarker, Path.of("."), javaHome, productGradleHome);
	}

	/** Like {@link #system(String, Path, Supplier)}, with the Gradle user home choice of the four-argument form. */
	static Fabric1211ProcessRunner system(String readinessMarker, Path distributionRoot, Supplier<Path> javaHome,
			java.util.function.BooleanSupplier productGradleHome) {
		return new SystemProcessRunner(readinessMarker, distributionRoot, javaHome, productGradleHome);
	}

	record ProcessResult(int exitCode, boolean readinessMarkerSeen, String runtimeFailureCode) {
		public ProcessResult(int exitCode, boolean readinessMarkerSeen) {
			this(exitCode, readinessMarkerSeen, null);
		}
	}

	final class SystemProcessRunner implements Fabric1211ProcessRunner {
		private static final Duration SERVER_STABILITY_WINDOW = Duration.ofSeconds(2);
		private final String readinessMarker;
		private final Path distributionRoot;
		private final Supplier<Path> javaHome;
		private final java.util.function.BooleanSupplier productGradleHome;

		private SystemProcessRunner(String readinessMarker, Path distributionRoot, Supplier<Path> javaHome,
				java.util.function.BooleanSupplier productGradleHome) {
			this.readinessMarker = readinessMarker;
			this.distributionRoot = java.util.Objects.requireNonNull(distributionRoot);
			this.javaHome = javaHome;
			this.productGradleHome = productGradleHome;
		}

		@Override public ProcessResult run(Path workspaceRoot, List<String> arguments, Duration timeout,
				Consumer<String> output) throws Exception {
			RuntimePlatform platform = RuntimePlatform.current();
			boolean windows = platform.operatingSystem() == RuntimePlatform.OperatingSystem.WINDOWS;
			boolean clientRun = isClientRun(arguments);

			List<String> command = wrapperCommand(windows, System.getenv("COPPERBENCH_STAGE5_GRADLE_EXECUTABLE"),
					java.nio.file.Files.isExecutable(workspaceRoot.resolve("gradlew")));
			command.addAll(daemonArguments(arguments, dev.copperbench.gradle.GradleCachePolicy.reuseDaemon(System.getenv())));
			var preferences = net.mcreator.preferences.PreferencesManager.PREFERENCES;
			if (preferences != null && preferences.gradle.offline.get()
					&& !arguments.contains("--offline") && !arguments.contains("-o"))
				command.add("--offline");
			Path resolvedJavaHome = javaHome == null ? null : javaHome.get();
			if (resolvedJavaHome == null) {
				String configuredJavaHome = System.getProperty("java.home");
				resolvedJavaHome = configuredJavaHome == null || configuredJavaHome.isBlank()
						? null : Path.of(configuredJavaHome);
			}
			// Keep the bundled JDKs visible to toolchain requests so Gradle does not try to download a JDK.
			if (resolvedJavaHome != null)
				command.add("-Porg.gradle.java.installations.paths="
						+ dev.copperbench.generator.BundledJdkLocator.toolchainInstallationPaths(distributionRoot, resolvedJavaHome));
			command.addAll(arguments);
			var resourceCapture = dev.copperbench.generator.ResourceDependencyCapture.prepare(workspaceRoot, command, output);
			ProcessBuilder builder = new ProcessBuilder(command).directory(workspaceRoot.toFile())
					.redirectErrorStream(true);
			if (resolvedJavaHome != null) {
				builder.environment().put("JAVA_HOME", resolvedJavaHome.toAbsolutePath().normalize().toString());
			}
			if (productGradleHome.getAsBoolean())
				configureGradleHome(builder.environment(), net.mcreator.io.UserFolderManager.getGradleHome().toPath());
			if (resolvedJavaHome != null)
				dev.copperbench.gradle.GradleRuntimeCompatibility.configure(resolvedJavaHome, builder.environment(), output);
			Process process;
			boolean observedSuccessfulExit = false;
			try {
			if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Fabric process was cancelled before launch");
			try {
				process = builder.start();
			} catch (IOException exception) {
				throw new GradleProcessRunner.ProcessStartException(command.getFirst(), workspaceRoot, exception);
			}
			OwnedProcessTree tree = new OwnedProcessTree(process);
			try {
			AtomicBoolean marker = new AtomicBoolean();
			AtomicBoolean serverReady = new AtomicBoolean();
			AtomicBoolean serverFatal = new AtomicBoolean();
			AtomicReference<Exception> readFailure = new AtomicReference<>();
			AtomicReference<String> runtimeFailureCode = new AtomicReference<>();
			Thread reader = Thread.startVirtualThread(() -> {
				try (BufferedReader lines = new BufferedReader(
						new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
					String line;
					while ((line = lines.readLine()) != null) {
						output.accept(line);
						if (line.contains(readinessMarker)) marker.set(true);
						if (isMinecraftServerReadyLine(line)) serverReady.set(true);
						if (isMinecraftServerFatalLine(line)) serverFatal.set(true);
						if (clientRun) {
							String code = graphicalFailureCode(platform.operatingSystem(), line);
							if (code != null) runtimeFailureCode.compareAndSet(null, code);
						}
					}
				} catch (Exception exception) {
					readFailure.set(exception);
				}
			});

			boolean noTimeout = timeout == null || timeout.isZero() || timeout.isNegative();
			Instant deadline = noTimeout ? null : Instant.now().plus(timeout);
			boolean serverRun = isServerRun(arguments);
			Instant serverReadyAt = null;
			while (process.isAlive() && (noTimeout || Instant.now().isBefore(deadline))) {
				if (readFailure.get() != null) throw readFailure.get();
				if (Thread.currentThread().isInterrupted()) {
					destroy(process, tree);
					throw new InterruptedException("Fabric process was cancelled");
				}
				if (serverRun && serverFatal.get()) {
					destroy(process, tree);
					reader.join(Duration.ofSeconds(10));
					return new ProcessResult(1, false);
				}
				boolean ready = clientRun ? marker.get() : serverRun && marker.get() && serverReady.get();
				if (serverRun && ready) {
					if (serverReadyAt == null) serverReadyAt = Instant.now();
					if (stabilityWindowSatisfied(serverReadyAt, Instant.now())) {
						destroy(process, tree);
						reader.join(Duration.ofSeconds(10));
						return new ProcessResult(0, !serverFatal.get());
					}
				}
				process.waitFor(200, TimeUnit.MILLISECONDS);
			}
			if (process.isAlive() && !noTimeout) {
				destroy(process, tree);
				reader.join(Duration.ofSeconds(10));
				return new ProcessResult(124, clientRun ? marker.get()
						: serverRun && marker.get() && serverReady.get() && !serverFatal.get(), runtimeFailureCode.get());
			}
			reader.join(Duration.ofSeconds(10));
			if (reader.isAlive()) throw new IOException("Process output did not close after exit; result is unconfirmed");
			if (readFailure.get() != null) throw readFailure.get();
			observedSuccessfulExit = process.exitValue() == 0;
			boolean stableServerExit = serverRun && stabilityWindowSatisfied(serverReadyAt, Instant.now());
			return new ProcessResult(process.exitValue(),
					clientRun ? marker.get()
							: serverRun ? stableServerExit && marker.get() && serverReady.get() && !serverFatal.get()
								: marker.get(), runtimeFailureCode.get());
			} finally {
				// waitFor/join throw on cancellation before the loop can observe the interrupt flag.
				// Keep cleanup on every exceptional path, including failures in the output consumer.
				if (process.isAlive()) destroy(process, tree);
			}
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw exception;
			} finally {
				if (resourceCapture != null) resourceCapture.finish(observedSuccessfulExit);
			}
		}

		static void configureGradleHome(java.util.Map<String, String> environment, Path productGradleHome) {
			String configured = dev.copperbench.generator.WorkspaceExecutionEnvironment
					.gradleHome(environment, productGradleHome);
			// Match GUI setup: this directory holds the chosen mirror init script and downloaded dependencies.
			// Explicit caller overrides remain authoritative.
			environment.put("GRADLE_USER_HOME", configured);
		}

		static void destroy(Process process, OwnedProcessTree tree) {
			tree.collect();
			List<ProcessHandle> descendants = tree.liveDescendants();
			boolean interrupted = Thread.interrupted();
			try {
				descendants.forEach(ProcessHandle::destroy);
				process.destroy();
				if (!waitForExit(process.toHandle(), descendants, Duration.ofSeconds(5))) {
					// The Gradle wrapper can exit before its JavaExec/Minecraft child. Keep the descendants recorded
					// earlier, add what the survivors started since, and force every survivor instead of treating
					// root exit as cleanup.
					destroyForcibly(process, tree);
					waitForExit(process.toHandle(), tree.liveDescendants(), Duration.ofSeconds(5));
				}
			} catch (InterruptedException exception) {
				interrupted = true;
				destroyForcibly(process, tree);
			} finally {
				if (interrupted) Thread.currentThread().interrupt();
			}
		}

		/** Never lists descendants of an exited root: that snapshot can include unrelated processes on Windows. */
		private static void destroyForcibly(Process process, OwnedProcessTree tree) {
			tree.collect();
			tree.liveDescendants().forEach(ProcessHandle::destroyForcibly);
			if (process.isAlive()) process.destroyForcibly();
		}

		private static boolean waitForExit(ProcessHandle root, List<ProcessHandle> descendants, Duration timeout)
				throws InterruptedException {
			long deadline = System.nanoTime() + timeout.toNanos();
			while (root.isAlive() || descendants.stream().anyMatch(ProcessHandle::isAlive)) {
				if (System.nanoTime() >= deadline) return false;
				Thread.sleep(50);
			}
			return true;
		}

		static boolean stabilityWindowSatisfied(Instant serverReadyAt, Instant now) {
			return serverReadyAt != null
					&& Duration.between(serverReadyAt, now).compareTo(SERVER_STABILITY_WINDOW) >= 0;
		}
	}

	/**
	 * The workspace wrapper is addressed relative to the process directory. A bare {@code gradlew.bat} relies on
	 * cmd's current-directory search, which {@code NoDefaultCurrentDirectoryInExePath} disables.
	 */
	static List<String> wrapperCommand(boolean windows, String configuredGradle, boolean launcherExecutable) {
		boolean configured = configuredGradle != null && !configuredGradle.isBlank();
		List<String> command = new ArrayList<>();
		if (windows) {
			command.add("cmd.exe");
			command.add("/c");
			command.add(configured ? configuredGradle : ".\\gradlew.bat");
		} else {
			// An adopted project may lack the executable bit, and its wrapper must not be changed to run it.
			if (!configured && !launcherExecutable) command.add("sh");
			command.add(configured ? configuredGradle : "./gradlew");
		}
		return command;
	}

	/** A reused daemon exits after this much idle time; Gradle's own default keeps it for three hours. */
	Duration DAEMON_IDLE_TIMEOUT = Duration.ofMinutes(10);

	/**
	 * Builds, GameTests, datagen and exports reuse a warm daemon. A single-use daemon repeats JVM start,
	 * plugin loading and Loom configuration for every task: a one-line Fabric 1.21.1 edit built in about
	 * 27 seconds that way and in about 8 seconds on a warm daemon. Client and server runs stay single-use so
	 * the game remains a descendant of the wrapper process that a stop request terminates. A workspace's own
	 * {@code org.gradle.daemon=false} still applies, because no {@code --daemon} flag is passed.
	 */
	static List<String> daemonArguments(List<String> arguments, boolean reuseDaemon) {
		if (!reuseDaemon || isClientRun(arguments) || isServerRun(arguments)) return List.of("--no-daemon");
		return List.of("-Dorg.gradle.daemon.idletimeout=" + DAEMON_IDLE_TIMEOUT.toMillis());
	}

	static boolean isClientRun(List<String> arguments) {
		return arguments.stream().anyMatch(argument -> argument.equals("runClient") || argument.endsWith(":runClient"));
	}

	static boolean isServerRun(List<String> arguments) {
		return arguments.stream().anyMatch(argument -> argument.equals("runServer") || argument.endsWith(":runServer"));
	}

	static boolean isMinecraftServerReadyLine(String line) {
		return line != null && line.contains("Done (") && line.contains("For help, type \"help\"");
	}

	static boolean isMinecraftClientRenderingLine(String line) {
		// Atlas creation on the render thread is observed after graphics initialization.
		// Mod initialization and audio startup can occur without a usable game window.
		return line != null && line.contains("[Render thread/INFO]")
				&& line.matches(".*\\bCreated: [1-9][0-9]*x[1-9][0-9]*x[0-9]+ [a-z0-9_.-]+:[a-z0-9_./-]+-atlas(?:\\s.*)?$");
	}

	static boolean isMinecraftServerFatalLine(String line) {
		if (line == null) return false;
		return line.contains("/FATAL]")
				|| line.contains("Attempted to load class") && line.contains("DEDICATED_SERVER")
				|| line.contains("Exception in server tick loop")
				|| line.contains("Encountered an unexpected exception");
	}

	static String graphicalFailureCode(RuntimePlatform.OperatingSystem operatingSystem, String line) {
		if (operatingSystem == RuntimePlatform.OperatingSystem.LINUX) return linuxGraphicalFailureCode(line);
		if (operatingSystem == RuntimePlatform.OperatingSystem.WINDOWS
				&& line != null && line.toLowerCase(Locale.ROOT)
				.contains("wgl: the driver does not appear to support opengl"))
			return "WINDOWS_OPENGL_INITIALIZATION_FAILED";
		return null;
	}

	static String linuxGraphicalFailureCode(String line) {
		if (line == null) return null;
		String normalized = line.toLowerCase(Locale.ROOT);
		if (normalized.contains("the display environment variable is missing")
				|| normalized.contains("failed to open display")
				|| normalized.contains("cannot open display")
				|| normalized.contains("failed to connect to display")
				|| normalized.contains("failed to connect to wayland display")
				|| normalized.contains("glfw_platform_unavailable"))
			return "LINUX_DISPLAY_UNAVAILABLE";
		if (normalized.contains("libgl error")
				|| normalized.contains("glxbadfbconfig")
				|| normalized.contains("egl_bad")
				|| normalized.contains("failed to create opengl context")
				|| normalized.contains("could not create gl context")
				|| normalized.contains("couldn't find a valid opengl pixel format"))
			return "LINUX_OPENGL_INITIALIZATION_FAILED";
		if (normalized.contains("failed to initialize glfw") || normalized.contains("glfw error"))
			return "LINUX_GLFW_INITIALIZATION_FAILED";
		return null;
	}
}
