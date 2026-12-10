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

package net.mcreator.ui;

import dev.copperbench.ProductIdentity;
import dev.copperbench.net.OfflineWebAPI;
import dev.copperbench.gradle.GradleDistributionPool;
import dev.copperbench.network.ChinaMirrorService;
import net.mcreator.Launcher;
import net.mcreator.blockly.data.BlocklyLoader;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import net.mcreator.io.FileIO;
import net.mcreator.io.net.analytics.AnalyticsConstants;
import net.mcreator.io.net.analytics.DeviceInfo;
import net.mcreator.io.net.analytics.GoogleAnalytics;
import net.mcreator.io.net.api.IWebAPI;
import net.mcreator.minecraft.DataListLoader;
import net.mcreator.plugin.MCREvent;
import net.mcreator.plugin.PluginLoader;
import net.mcreator.plugin.events.ApplicationClosedEvent;
import net.mcreator.plugin.events.ApplicationFullyLoadedEvent;
import net.mcreator.plugin.events.ApplicationLoadedEvent;
import net.mcreator.plugin.events.PreGeneratorsLoadingEvent;
import net.mcreator.plugin.modapis.ModAPIManager;
import net.mcreator.preferences.PreferencesManager;
import net.mcreator.ui.action.impl.AboutAction;
import net.mcreator.ui.chromium.CefUtils;
import net.mcreator.ui.chromium.WebView;
import net.mcreator.ui.component.util.DiscordClient;
import net.mcreator.ui.component.util.ThreadUtil;
import net.mcreator.ui.dialogs.ChinaNetworkSetupDialog;
import net.mcreator.ui.dialogs.preferences.PreferencesDialog;
import net.mcreator.ui.help.HelpLoader;
import net.mcreator.ui.init.*;
import net.mcreator.ui.laf.themes.ThemeManager;
import net.mcreator.ui.mcp.MCreatorMcp;
import net.mcreator.ui.mcp.MCreatorMcpManager;
import net.mcreator.ui.notifications.StartupNotifications;
import net.mcreator.ui.workspace.selector.RecentWorkspaceEntry;
import net.mcreator.ui.workspace.selector.WorkspaceSelector;
import net.mcreator.util.MCreatorVersionNumber;
import net.mcreator.util.SingleAppHandler;
import net.mcreator.workspace.CorruptedWorkspaceFileException;
import net.mcreator.workspace.MissingGeneratorFeaturesException;
import net.mcreator.workspace.UnsupportedGeneratorException;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.VariableTypeLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public final class MCreatorApplication {

	private static final Logger LOG = LogManager.getLogger("Application");

	public static final IWebAPI WEB_API = new OfflineWebAPI();
	public static final String SERVER_DOMAIN = "https://mcreator.net";
	public static boolean isInternet = true;

	private static boolean applicationStarted = false;

	private final List<MCreator> openMCreators = new CopyOnWriteArrayList<>();
	private final List<dev.copperbench.shell.GradleProjectWindow> openGradleProjects = new CopyOnWriteArrayList<>();
	private volatile boolean closingApplication;

	private WorkspaceSelector workspaceSelector;
	private DeviceInfo deviceInfo;
	private GoogleAnalytics analytics;
	private DiscordClient discordClient;
	private TaskbarIntegration taskbarIntegration;
	private MCreatorMcpManager mcreatorMcp;

	private final SingleAppHandler singleAppHandler;

	private MCreatorApplication(List<String> launchArguments) {
		singleAppHandler = new SingleAppHandler(launchArguments, relaunchArgs ->
				// Logic that runs if the user started another MCreator and we, as the first instance, handle it instead
				SwingUtilities.invokeLater(() -> {
					// First try to open new MCreator frame based on relaunchArgs
					if (!openMCreatorFromArgs(relaunchArgs)) {
						// If we fail or relaunchArgs are empty, we either open the workspace selector
						// or bring the existing MCreator to the front
						if (openMCreators.isEmpty() && !openGradleProjects.isEmpty()) {
							SingleAppHandler.bringToFront(openGradleProjects.getFirst());
						} else if (openMCreators.isEmpty()) {
							SingleAppHandler.bringToFront(workspaceSelector);
						} else {
							SingleAppHandler.bringToFront(openMCreators.getFirst());
						}
					}
				}));

		// Check if we are the first instance and if not, send args to the first instance and close ourselves
		if (!singleAppHandler.tryAcquireLock()) {
			LOG.warn("Another instance of MCreator is already running. Reusing it with args: {}", launchArguments);
			System.exit(0);
		}

		final SplashScreen splashScreen = new SplashScreen();

		new Thread(() -> {
			splashScreen.setProgress(5, dev.copperbench.shell.UiLocalePreferences.text("正在加载插件", "Loading plugins"));

			PluginLoader.initInstance();

			MCREvent.event(new ApplicationLoadedEvent(this));

			// As plugins are now loaded, preferences from Java plugins can now be loaded
			PreferencesManager.initNonCore();

			splashScreen.setProgress(10, dev.copperbench.shell.UiLocalePreferences.text("正在加载界面主题", "Loading UI themes"));

			// We load UI theme now as theme plugins are loaded at this point
			ThemeManager.loadThemes();

			splashScreen.setProgress(15, dev.copperbench.shell.UiLocalePreferences.text("正在加载界面核心", "Loading UI core"));

			UIRES.preloadImages();

			// Now that UIRES is loaded, we can load the theme (theme can use UIRES icons)
			ThemeManager.applySelectedTheme();

			taskbarIntegration = new TaskbarIntegration();

			splashScreen.setProgress(25, dev.copperbench.shell.UiLocalePreferences.text("正在加载界面组件", "Loading interface components"));

			// preload CEF into RAM so it loads faster when needed
			WebView.preload();

			// preload help entries cache
			HelpLoader.preloadCache();

			// load translations after plugins are loaded
			L10N.initTranslations();

			splashScreen.setProgress(35, dev.copperbench.shell.UiLocalePreferences.text("正在加载插件数据", "Loading plugin data"));

			// load datalists and icons for them after plugins are loaded
			BlockItemIcons.init();
			DataListLoader.preloadCache();

			splashScreen.setProgress(45, dev.copperbench.shell.UiLocalePreferences.text("正在建立插件缓存", "Building plugin cache"));

			// load templates for image makers
			ImageMakerTexturesCache.init();
			ArmorMakerTexturesCache.init();

			splashScreen.setProgress(55, dev.copperbench.shell.UiLocalePreferences.text("正在加载插件数据", "Loading plugin data"));

			// load apis defined by plugins after plugins are loaded
			ModAPIManager.initAPIs();

			// load variable elements
			VariableTypeLoader.loadVariableTypes();

			// load special files for Blockly
			BlocklyJavaScriptsLoader.init();
			BlocklyToolboxesLoader.init();

			splashScreen.setProgress(60, dev.copperbench.shell.UiLocalePreferences.text("正在处理插件数据", "Processing plugin data"));

			// load blockly blocks after plugins are loaded
			BlocklyLoader.init();

			// load entity animations for the Java Model animation editor
			EntityAnimationsLoader.init();

			// register mod element types
			ModElementTypeLoader.loadModElements();

			splashScreen.setProgress(70, dev.copperbench.shell.UiLocalePreferences.text("正在加载生成器", "Loading generators"));

			MCREvent.event(new PreGeneratorsLoadingEvent(this));

			Set<String> fileNamesUnordered = PluginLoader.INSTANCE.getResources(Pattern.compile("generator\\.yaml"));
			List<String> fileNames = new ArrayList<>(fileNamesUnordered);
			Collections.sort(fileNames);
			int i = 0;
			for (String generator : fileNames) {
				splashScreen.setProgress(70 + i * ((90 - 70) / fileNames.size()),
						dev.copperbench.shell.UiLocalePreferences.text("正在加载生成器：", "Loading generators: ") + generator.split("/")[0]);
				LOG.info("Loading generator: {}", generator);
				generator = generator.replace("/generator.yaml", "");
				try {
					Generator.GENERATOR_CACHE.put(generator, new GeneratorConfiguration(generator));
				} catch (Exception e) {
					LOG.error("Failed to load generator: {}", generator, e);
				}
				i++;
			}

			splashScreen.setProgress(93, dev.copperbench.shell.UiLocalePreferences.text("正在初始化用户会话", "Starting user session"));

			deviceInfo = new DeviceInfo();
			isInternet = MCreatorApplication.WEB_API.initAPI();

			analytics = new GoogleAnalytics(deviceInfo);
			analytics.trackPage(AnalyticsConstants.PAGE_LAUNCH);

			discordClient = new DiscordClient();

			mcreatorMcp = new MCreatorMcpManager();

			// Do not externalize this text
			discordClient.updatePresence("Just opened", "Version " + Launcher.version.getMajorString());

			splashScreen.setProgress(100, dev.copperbench.shell.UiLocalePreferences.text("正在打开 Copperbench", "Opening Copperbench"));

			try {
				if (Desktop.getDesktop().isSupported(Desktop.Action.APP_ABOUT))
					Desktop.getDesktop().setAboutHandler(_ -> AboutAction.showDialog(null));

				if (Desktop.getDesktop().isSupported(Desktop.Action.APP_PREFERENCES))
					Desktop.getDesktop().setPreferencesHandler(_ -> new PreferencesDialog(null));

				if (Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_HANDLER))
					Desktop.getDesktop().setQuitHandler((_, _) -> MCreatorApplication.this.closeApplication());
			} catch (Exception e) {
				LOG.warn("Failed to register desktop handlers", e);
			}

			ThreadUtil.runOnSwingThreadAndWait(() -> {
				// Prepare workspace selector on swing thread before closing splash screen
				workspaceSelector = new WorkspaceSelector(this, this::openWorkspaceInMCreator);

				// Make sure splash screen is closed on the swing thread before we continue
				splashScreen.dispose();
				if (!ChinaMirrorService.hasBeenPrompted()) {
					// First-run modal prompts need a visible owner in the taskbar before a workspace is opened.
					workspaceSelector.setVisible(true);
					workspaceSelector.toFront();
				}
				ChinaNetworkSetupDialog.promptIfNeeded(workspaceSelector);
				ChinaMirrorService.syncUserHome();
				GradleDistributionPool.seedPackagedDistributions();
			});

			SwingUtilities.invokeLater(() -> {
				if (!openMCreatorFromArgs(launchArguments)) {
					showWorkspaceSelector();
				}
			});

			MCREvent.event(new ApplicationFullyLoadedEvent(this));

			LOG.debug("Application loader finished");
		}, "Application-Loader").start();
	}

	private boolean openMCreatorFromArgs(List<String> launchArguments) {
		if (launchArguments.isEmpty())
			return false;

		String lastArg = launchArguments.getLast();
		if (lastArg.length() >= 2 && lastArg.charAt(0) == '"' && lastArg.charAt(lastArg.length() - 1) == '"')
			lastArg = lastArg.substring(1, lastArg.length() - 1);
		File passedFile = new File(lastArg);
		if (passedFile.isDirectory()) {
			// A project folder (ADR-0020): its .mcreator workspace when it has one, otherwise the Gradle project
			File workspaceFile = workspaceFileInFolder(passedFile);
			if (workspaceFile == null)
				return openGradleProject(passedFile) != null;
			passedFile = workspaceFile;
		}
		if (passedFile.isFile() && passedFile.getName().endsWith(".mcreator")) {
			MCreator mcreator = openWorkspaceInMCreator(passedFile);
			StartupNotifications.handleStartupNotifications(mcreator);
			return true;
		}
		return false;
	}

	public GoogleAnalytics getAnalytics() {
		return analytics;
	}

	public DeviceInfo getDeviceInfo() {
		return deviceInfo;
	}

	public static void createApplication(List<String> arguments) {
		if (!applicationStarted) {
			SwingUtilities.invokeLater(() -> new MCreatorApplication(arguments));
			applicationStarted = true;
		}
	}

	public WorkspaceSelector getWorkspaceSelector() {
		return workspaceSelector;
	}

	/**
	 * @param workspaceFile File of the .mcreator workspace definition
	 * @return MCreator if new instance, null if existing is open or open failed
	 */
	public MCreator openWorkspaceInMCreator(File workspaceFile) {
		return openWorkspaceInMCreator(workspaceFile, false);
	}

	/**
	 * @param workspaceFile   File of the .mcreator workspace definition
	 * @param forceRegenerate If true, the workspace will be regenerated
	 * @return MCreator if new instance, null if existing is open or open failed
	 */
	public MCreator openWorkspaceInMCreator(File workspaceFile, boolean forceRegenerate) {
		if (workspaceFile.isDirectory()) {
			File folderWorkspace = workspaceFileInFolder(workspaceFile);
			if (folderWorkspace == null) {
				openGradleProject(workspaceFile);
				return null;
			}
			return openWorkspaceInMCreator(folderWorkspace, forceRegenerate);
		}
		this.workspaceSelector.setCursor(new Cursor(Cursor.WAIT_CURSOR));
		try {
			Workspace workspace = Workspace.readFromFS(workspaceFile, this.workspaceSelector);
			if (forceRegenerate)
				workspace.requireRegenerate();
			if (workspace.getMCreatorVersion() > Launcher.version.versionlong
					&& !MCreatorVersionNumber.isBuildNumberDevelopment(workspace.getMCreatorVersion())) {
				ThreadUtil.runOnSwingThreadAndWait(() -> JOptionPane.showMessageDialog(workspaceSelector,
						L10N.t("dialog.workspace.open_failed_message"), L10N.t("dialog.workspace.open_failed_title"),
						JOptionPane.ERROR_MESSAGE));
			} else {
				AtomicReference<MCreator> openResult = new AtomicReference<>(null);

				ThreadUtil.runOnSwingThreadAndWait(() -> {
					MCreator mcreator = MCreator.create(this, workspace);
					if (!this.openMCreators.contains(mcreator)) {
						this.workspaceSelector.setVisible(false);
						this.addMCreator(mcreator);
						mcreator.setVisible(true);
						mcreator.requestFocusInWindow();
						mcreator.toFront();
						analytics.trackPage(AnalyticsConstants.PAGE_WORKSPACE_OPEN,
								mcreator.getWorkspaceSettings().getCurrentGenerator());
						openResult.set(mcreator);
					} else { // already open, just focus it
						LOG.info("Trying to open already open workspace, bringing it to the front.");
						for (MCreator openmcreator : openMCreators) {
							if (openmcreator.equals(mcreator)) {
								openmcreator.requestFocusInWindow();
								openmcreator.toFront();
							}
						}
					}
				});

				this.workspaceSelector.addOrUpdateRecentWorkspace(
						new RecentWorkspaceEntry(workspace, workspaceFile, Launcher.version.getFullString()));

				return openResult.get();
			}
		} catch (CorruptedWorkspaceFileException corruptedWorkspaceFile) {
			LOG.fatal("Failed to open workspace!", corruptedWorkspaceFile);

			File backupsDir = new File(workspaceFile.getParentFile(), ".mcreator/workspaceBackups");
			if (backupsDir.isDirectory()) {
				String[] files = backupsDir.list();
				if (files != null) {
					ThreadUtil.runOnSwingThreadAndWait(() -> {
						String[] backups = Arrays.stream(files).filter(e -> e.contains(".mcreator-backup"))
								.sorted(Collections.reverseOrder()).toArray(String[]::new);
						String selected = (String) JOptionPane.showInputDialog(this.workspaceSelector,
								L10N.t("dialog.workspace.got_corrupted_message"),
								L10N.t("dialog.workspace.got_corrupted_title"), JOptionPane.QUESTION_MESSAGE, null,
								backups, "");
						if (selected != null) {
							File backup = new File(backupsDir, selected);
							FileIO.copyFile(backup, workspaceFile);
							openWorkspaceInMCreator(workspaceFile);
						} else {
							reportFailedWorkspaceOpen(new IOException("User canceled workspace backup restoration",
									corruptedWorkspaceFile));
						}
					});
				}
			} else {
				reportFailedWorkspaceOpen(
						new IOException("Corrupted workspace file and no backups found", corruptedWorkspaceFile));
			}
		} catch (MissingGeneratorFeaturesException e) {
			LOG.error("Failed to open workspace due to missing plugins", e);
		} catch (IOException | UnsupportedGeneratorException e) {
			LOG.error("Failed to open workspace!", e);
			reportFailedWorkspaceOpen(e);
		} finally {
			this.workspaceSelector.setCursor(new Cursor(Cursor.DEFAULT_CURSOR));
		}

		return null;
	}

	/** The folder's only {@code .mcreator} file, or {@code null} when it has none or more than one. */
	static File workspaceFileInFolder(File folder) {
		File[] workspaceFiles = folder.listFiles(file -> file.isFile() && file.getName().endsWith(".mcreator"));
		return workspaceFiles != null && workspaceFiles.length == 1 ? workspaceFiles[0] : null;
	}

	/**
	 * Opens a Gradle project Copperbench did not create in its own window (ADR-0020), or brings the window that
	 * already has it to the front.
	 *
	 * @return the project's window, or {@code null} when the folder could not be opened
	 */
	public dev.copperbench.shell.GradleProjectWindow openGradleProject(File folder) {
		java.nio.file.Path root = canonical(folder.toPath());
		for (dev.copperbench.shell.GradleProjectWindow open : openGradleProjects) {
			if (canonical(open.root()).equals(root)) {
				ThreadUtil.runOnSwingThreadAndWait(() -> {
					open.toFront();
					open.requestFocus();
				});
				return open;
			}
		}
		AtomicReference<dev.copperbench.shell.GradleProjectWindow> opened = new AtomicReference<>();
		ThreadUtil.runOnSwingThreadAndWait(() -> {
			workspaceSelector.setCursor(new Cursor(Cursor.WAIT_CURSOR));
			try {
				dev.copperbench.shell.GradleProjectWindow window = dev.copperbench.shell.GradleProjectWindow.open(root,
						this::openWorkspaceInMCreator, this::gradleProjectClosed);
				workspaceSelector.setVisible(false);
				openGradleProjects.add(window);
				window.setVisible(true);
				window.toFront();
				opened.set(window);
				var identity = window.identity();
				workspaceSelector.addOrUpdateRecentWorkspace(new RecentWorkspaceEntry(identity.name(), root.toFile(),
						switch (identity.loader()) {
							case "fabric" -> net.mcreator.generator.GeneratorFlavor.FABRIC;
							case "neoforge" -> net.mcreator.generator.GeneratorFlavor.NEOFORGE;
							default -> net.mcreator.generator.GeneratorFlavor.UNKNOWN;
						}));
			} catch (dev.copperbench.core.workspace.project.GradleProjectDetector.NotAProjectException notAProject) {
				// A folder with exactly one .mcreator file was opened as that workspace before reaching here
				String message = switch (notAProject.code()) {
					case dev.copperbench.core.workspace.project.GradleProjectDetector.NOT_A_PROJECT ->
							dev.copperbench.shell.UiLocalePreferences.text("这个文件夹里没有 build.gradle 或 build.gradle.kts，不是可以打开的 Gradle 工程。",
									"This folder has no build.gradle or build.gradle.kts, so it is not a Gradle project to open.");
					case dev.copperbench.core.workspace.project.GradleProjectDetector.MCREATOR_WORKSPACE ->
							dev.copperbench.shell.UiLocalePreferences.text("这个文件夹里有多个 .mcreator 工作区文件，请直接打开其中一个。",
									"This folder holds more than one .mcreator workspace file; open one of them directly.");
					default -> notAProject.getMessage();
				};
				JOptionPane.showMessageDialog(workspaceSelector, message,
						dev.copperbench.shell.UiLocalePreferences.text("无法打开这个文件夹", "This folder cannot be opened"),
						JOptionPane.WARNING_MESSAGE);
			} catch (dev.copperbench.core.workspace.WorkspaceWriteLockedException locked) {
				JOptionPane.showMessageDialog(workspaceSelector, dev.copperbench.shell.UiLocalePreferences.text(
								"这个工程已在另一个 Copperbench 窗口或命令行会话中打开。关闭那边后再试。",
								"This project is already open in another Copperbench window or command-line session. Close it there and try again."),
						dev.copperbench.shell.UiLocalePreferences.text("工程已打开", "Project already open"),
						JOptionPane.WARNING_MESSAGE);
			} catch (IOException | RuntimeException failure) {
				LOG.error("Failed to open the Gradle project {}", root, failure);
				JOptionPane.showMessageDialog(workspaceSelector,
						L10N.t("dialog.workspace.is_not_valid_message") + failure.getMessage(),
						L10N.t("dialog.workspace.is_not_valid_title"), JOptionPane.ERROR_MESSAGE);
			} finally {
				workspaceSelector.setCursor(new Cursor(Cursor.DEFAULT_CURSOR));
			}
		});
		return opened.get();
	}

	private void gradleProjectClosed(dev.copperbench.shell.GradleProjectWindow window) {
		openGradleProjects.remove(window);
		if (!closingApplication && openMCreators.isEmpty() && openGradleProjects.isEmpty())
			closeApplication();
	}

	private static java.nio.file.Path canonical(java.nio.file.Path path) {
		try {
			return path.toRealPath();
		} catch (IOException | RuntimeException ignored) {
			return path.toAbsolutePath().normalize();
		}
	}

	private void reportFailedWorkspaceOpen(Exception e) {
		ThreadUtil.runOnSwingThreadAndWait(() -> JOptionPane.showMessageDialog(this.workspaceSelector,
				L10N.t("dialog.workspace.is_not_valid_message") + e.getMessage(),
				L10N.t("dialog.workspace.is_not_valid_title"), JOptionPane.ERROR_MESSAGE));
	}

	public void closeApplication() {
		LOG.debug("Closing any potentially open MCreator windows");

		AtomicBoolean canNotClose = new AtomicBoolean();
		ThreadUtil.runOnSwingThreadAndWait(() -> {
			// create list copy, so we don't modify the list we iterate
			List<MCreator> mcreatorsTmp = new ArrayList<>(openMCreators);
			for (MCreator mcreator : mcreatorsTmp) {
				LOG.info("Attempting to close MCreator window with workspace: {}", mcreator.getWorkspace());
				if (!mcreator.closeThisMCreator(false)) {
					canNotClose.set(true);
					return;
				}
			}
			closingApplication = true;
			for (dev.copperbench.shell.GradleProjectWindow project : new ArrayList<>(openGradleProjects)) {
				if (!project.closeWindow()) {
					canNotClose.set(true);
					break;
				}
			}
			closingApplication = false;
		});
		if (canNotClose.get())
			return; // if we fail to close all windows, we cancel the application close

		MCREvent.event(new ApplicationClosedEvent(this));

		LOG.debug("Performing exit tasks");
		PreferencesManager.savePreferences(); // store any potential preferences changes
		analytics.trackPageSync(AnalyticsConstants.PAGE_CLOSE); // track app close in sync mode

		discordClient.close(); // close discord client

		// dispose all windows
		try {
			LOG.debug("Stopping AWT thread");
			Arrays.stream(Window.getWindows()).forEach(Window::dispose);
		} catch (Exception ignored) {
		}

		// Close CEF
		CefUtils.close();

		try {
			PluginLoader.INSTANCE.close();
		} catch (IOException e) {
			LOG.warn("Failed to close plugin loader", e);
		}

		singleAppHandler.close();

		try {
			Thread.sleep(1000); // additional sleep for more robustness
		} catch (Exception ignored) {
		}

			LOG.debug("Exiting {}", ProductIdentity.NAME);
		System.exit(0); // actually exit MCreator
	}

	void showWorkspaceSelector() {
		workspaceSelector.setVisible(true);

		StartupNotifications.handleStartupNotifications(workspaceSelector);
	}

	List<RecentWorkspaceEntry> getRecentWorkspaces() {
		return workspaceSelector.getRecentWorkspaces().getList();
	}

	private void addMCreator(MCreator mcreator) {
		openMCreators.add(mcreator);
		mcreatorMcp.registerMCreator(mcreator);
	}

	void removeMCreator(MCreator mcreator) {
		mcreatorMcp.unregisterMCreator(mcreator);
		openMCreators.remove(mcreator);
	}

	public int getOpenMCreatorsCount() {
		return openMCreators.size();
	}

	public Collection<MCreator> getOpenMCreators() {
		return Collections.unmodifiableCollection(openMCreators);
	}

	/** The open windows of Gradle projects Copperbench did not create (ADR-0020). */
	public List<dev.copperbench.shell.GradleProjectWindow> getOpenGradleProjects() {
		return openGradleProjects;
	}

	public DiscordClient getDiscordClient() {
		return discordClient;
	}

	public TaskbarIntegration getTaskbarIntegration() {
		return taskbarIntegration;
	}

	@Nullable public MCreatorMcp getMCreatorMcp() {
		return mcreatorMcp.getMCP();
	}

}
