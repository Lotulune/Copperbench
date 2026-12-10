/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.mcp;

import net.mcreator.preferences.PreferencesEntry;
import net.mcreator.preferences.PreferencesManager;
import net.mcreator.preferences.data.PreferencesData;
import net.mcreator.ui.mcp.MCreatorMcpManager;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class UpstreamMcpPolicyTest {

	@Test void upstreamServerIsNeverAllowed() {
		assertFalse(UpstreamMcpPolicy.upstreamServerAllowed());
	}

	@Test void upstreamServerDoesNotStartEvenWhenItsPreferenceIsSet() throws Exception {
		PreferencesData previousPreferences = PreferencesManager.PREFERENCES;
		if (previousPreferences == null)
			PreferencesManager.PREFERENCES = new PreferencesData();
		var integrations = PreferencesManager.PREFERENCES.integrations;
		boolean previousEnable = integrations.mcpEnable.get();
		int previousPort = integrations.mcpPort.get();

		int port;
		try (ServerSocket probe = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
			port = probe.getLocalPort();
		}

		try {
			integrations.mcpEnable.set(true);
			integrations.mcpPort.set(port);

			try (MCreatorMcpManager manager = new MCreatorMcpManager()) {
				assertNull(manager.getMCP(), "the upstream MCP server must not be created");
				// Nothing listens on the configured port: it can be bound again.
				try (ServerSocket rebind = new ServerSocket(port, 0, InetAddress.getLoopbackAddress())) {
					assertEquals(port, rebind.getLocalPort());
				}
			}
		} finally {
			integrations.mcpEnable.set(previousEnable);
			integrations.mcpPort.set(previousPort);
			PreferencesManager.PREFERENCES = previousPreferences;
		}
	}

	@Test void upstreamServerPreferencesAreNotRegistered() {
		PreferencesData previousPreferences = PreferencesManager.PREFERENCES;
		try {
			PreferencesManager.PREFERENCES = new PreferencesData();
			Set<String> hidden = Set.of("mcpEnable", "mcpPort");
			for (List<PreferencesEntry<?>> entries : PreferencesManager.getPreferencesRegistry().values()) {
				for (PreferencesEntry<?> entry : entries)
					assertFalse(hidden.contains(entry.getID()),
							() -> "upstream MCP preference is registered and would be shown or loaded: " + entry.getID());
			}
		} finally {
			PreferencesManager.PREFERENCES = previousPreferences;
		}
	}

}
