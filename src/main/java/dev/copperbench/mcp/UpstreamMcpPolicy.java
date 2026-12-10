/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.mcp;

/**
 * Keeps the MCP server inherited from MCreator 2026.3 ({@code net.mcreator.ui.mcp}) switched off.
 *
 * <p>That server listens on a loopback HTTP port without authentication and edits the workspace of whichever
 * window is selected, outside Core's permission profiles, recovery points and audit log. Copperbench serves MCP
 * through {@link DesktopMcpRuntime} only. The upstream preference entries are not registered, so they are neither
 * shown in the preferences dialog nor read from saved preferences.</p>
 */
public final class UpstreamMcpPolicy {

	private UpstreamMcpPolicy() {
	}

	/**
	 * @return always {@code false}: the upstream MCP server never starts, whatever its preference says
	 */
	public static boolean upstreamServerAllowed() {
		return false;
	}

}
