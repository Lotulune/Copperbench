package dev.copperbench.core.application;

import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.core.workspace.WorkspaceState.Element;

import java.util.List;

/** Participates in a validated content transaction before its new revision becomes visible. */
@FunctionalInterface public interface WorkspaceMutationGateway {

	/** Read-only generation source plan; unavailable adapters report unknown instead of inferring ownership. */
	default com.google.gson.JsonObject previewGeneration(WorkspaceState state) {
		return GenerationPreflight.unknown(state, "GENERATION_PREFLIGHT_UNAVAILABLE");
	}

	/** File ownership supplied by the active generator; trailing-slash keys own a directory. Absent files are independently maintained. */
	default java.util.Map<String, String> workspaceSourceOwnership() {
		return java.util.Map.of();
	}

	/** Additional read-only Procedure checks using the backend's active generator/plugin metadata. */
	default List<dev.copperbench.procedure.ProcedureIr.ValidationIssue> procedureContextIssues(dev.copperbench.procedure.ProcedureIr ir) {
		return List.of();
	}

	/**
	 * Rewrites reference spellings in element values to the names the active generator maps, in place.
	 * Returns one {@code {path, from, to}} object per rewrite. Throws {@link ElementFieldException} for a
	 * reference that differs from {@code previousValues} and that the generator would replace with a fallback, and
	 * for any procedure reference that names no procedure, or one returning another type than the field reads.
	 */
	default com.google.gson.JsonArray canonicalizeReferences(String elementType, com.google.gson.JsonObject values,
			com.google.gson.JsonObject previousValues) {
		return new com.google.gson.JsonArray();
	}

	/** Read-only external triggers available to the active generator with its enabled APIs. */
	default com.google.gson.JsonArray procedureTriggerCatalog() {
		return new com.google.gson.JsonArray();
	}

	/** Read-only durable generator identity; a resource ID is not proof of runtime registration. */
	default com.google.gson.JsonObject elementIdentity(Element element) {
		return new com.google.gson.JsonObject();
	}

	/** Read-only comparison with the durable definition; implementations may expose reviewed reconciliation data. */
	default com.google.gson.JsonObject elementConfiguration(Element element) {
		return new com.google.gson.JsonObject();
	}

	/** Renders the exact source generator's baseline without writing or preserving user-code regions. */
	default java.util.Map<String, byte[]> versionCopyBaseline(com.google.gson.JsonObject document,
			java.util.Map<String, com.google.gson.JsonObject> definitions) throws Exception {
		throw new UnsupportedOperationException("Version copy baseline is unavailable for this backend.");
	}

	/** Initializes an already reserved new copy; never called for the source workspace. */
	default void generateVersionCopy(java.nio.file.Path workspaceFile) throws Exception {
		throw new UnsupportedOperationException("Version copy generation is unavailable for this backend.");
	}

	void persist(WorkspaceState before, WorkspaceState after, Operation operation, Element affectedElement)
			throws Exception;

	/** Persists a workspace-level structured-data mutation such as variables, tags, or language keys. */
	default void persistWorkspaceData(WorkspaceState before, WorkspaceState after, Operation operation)
			throws Exception {
	}

	/** Persists a validated multi-operation plan as one durable workspace transaction. */
	default void persistWorkspacePlan(WorkspaceState before, WorkspaceState after, List<Operation> operations)
			throws Exception {
	}

	/** Persists a validated workspace plan plus bounded file artifacts as one durable transaction. */
	default void persistWorkspacePlan(WorkspaceState before, WorkspaceState after, List<Operation> operations,
			List<WorkspacePlanArtifact> artifacts) throws Exception {
		if (artifacts == null || artifacts.isEmpty()) {
			persistWorkspacePlan(before, after, operations);
			return;
		}
		throw new UnsupportedOperationException("This mutation gateway does not support workspace plan artifacts");
	}

	/** Performs mutation-backend preflight checks that must agree between plan, preview, and apply. */
	default void validateWorkspacePlan(WorkspaceState before, WorkspaceState after) throws Exception {
	}

	/** Performs preflight for structured plan mutations plus bounded file artifacts. */
	default void validateWorkspacePlan(WorkspaceState before, WorkspaceState after,
			List<WorkspacePlanArtifact> artifacts) throws Exception {
		validateWorkspacePlan(before, after);
		if (artifacts != null && !artifacts.isEmpty())
			throw new UnsupportedOperationException("This mutation gateway does not support workspace plan artifacts");
	}

	/** Returns whether every bounded file artifact already has the exact durable bytes recorded by the plan. */
	default boolean workspacePlanArtifactsAlreadyApplied(List<WorkspacePlanArtifact> artifacts) throws Exception {
		return artifacts == null || artifacts.isEmpty();
	}

	/** Synchronizes durable product metadata after local history replaced workspace files. */
	default void persistRestoredRevision(WorkspaceState restored, long newRevision) throws Exception {
	}

	public static WorkspaceMutationGateway noOp() {
		return (_, _, _, _) -> {
		};
	}
}
