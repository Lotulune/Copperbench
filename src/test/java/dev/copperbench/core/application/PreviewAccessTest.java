package dev.copperbench.core.application;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.automation.security.TaskAuthorizationStore;
import dev.copperbench.core.contract.UiCore;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.tracks.PreviewCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PreviewAccessTest {
    final Clock clock = Clock.systemUTC();
    final UUID id = UUID.randomUUID();
    final RevisionedWorkspaceStore store = new RevisionedWorkspaceStore();
    final UiCore.RequestContext writable = new UiCore.RequestContext(UiCore.Actor.HEADLESS, UiCore.PermissionProfile.WORKSPACE);

    PreviewAccessTest() { store.register(state(id, "fabric-26.3")); }

    WorkspaceState state(UUID id, String target) {
        JsonObject generator = new JsonObject(); generator.addProperty("id", target);
        generator.addProperty("loader", "fabric"); generator.addProperty("minecraftVersion", "26.3"); generator.addProperty("state", "ready");
        return new WorkspaceState(id, "Preview", "mod", 0, false, generator, new JsonObject(), List.of());
    }

    WorkspaceApplicationService service(PreviewCapabilityCatalog policy) {
        return new WorkspaceApplicationService(store, new InMemoryWorkspaceTaskGateway(clock, UUID::randomUUID),
                WorkspaceMutationGateway.noOp(), null, null, null, clock, UUID::randomUUID, false,
                TaskAuthorizationStore.productDefault(clock), policy);
    }

    JsonObject request(String operation) {
        JsonObject value = JsonParser.parseString("{\"supportedVersions\":[\"1\"],\"expectedRevision\":0,\"generatorId\":\"fabric-26.3\"}").getAsJsonObject();
        value.addProperty("operation", operation); return value;
    }

    JsonObject send(WorkspaceApplicationService service, JsonObject request) {
        return service.preview(id, UUID.randomUUID(), request, writable);
    }

    JsonObject command(WorkspaceApplicationService service, String operation) {
        JsonObject value = request("command"); value.addProperty("command", operation);
        return send(service, value);
    }

    void code(JsonObject response, String code) { assertTrue(response.toString().contains(code), response.toString()); }

    // 26.3 left preview when the adopted generators replaced the Copperbench preview plugins, so no official track
    // requires a preview choice. The negotiation contract stays for future previews.

    @Test void noOfficialTrackRequiresAPreviewChoice() {
        var service = service(PreviewCapabilityCatalog.official());
        var result = send(service, JsonParser.parseString("{\"supportedVersions\":[\"1\"],\"operation\":\"catalog\"}").getAsJsonObject());
        assertEquals("succeeded", result.get("status").getAsString(), result.toString());
        assertEquals(10, result.getAsJsonArray("targets").size());
        assertTrue(result.getAsJsonArray("targets").asList().stream()
                .noneMatch(value -> value.getAsJsonObject().get("previewRequired").getAsBoolean()), result.toString());
        for (String target : List.of("fabric-26.3", "neoforge-26.3")) {
            JsonObject choice = request("opt_in"); choice.addProperty("generatorId", target);
            code(send(service, choice), "PREVIEW_TARGET_UNKNOWN");
        }
        code(command(service, "build_workspace"), "PREVIEW_TARGET_UNKNOWN");
    }

    @Test void supportedTrackCommandsNeedNoNegotiation() {
        var service = service(PreviewCapabilityCatalog.official());
        var build = service.execute(UiCore.Command.of(UUID.randomUUID(), id, 0, UiCore.Operation.BUILD_WORKSPACE, new JsonObject()), writable);
        assertEquals("accepted", build.result().status(), build.result().diagnostics().toString());
        // A client that still names the retired preview target gets the same answer.
        var named = service.execute(UiCore.Command.of(UUID.randomUUID(), id, 0, UiCore.Operation.BUILD_WORKSPACE, new JsonObject()),
                new UiCore.RequestContext(UiCore.Actor.HEADLESS, UiCore.PermissionProfile.WORKSPACE, false, "fabric-26.3"));
        assertEquals("accepted", named.result().status(), named.result().diagnostics().toString());
    }

    @Test void versionCopyToTheSupportedTrackNeedsNoPreviewChoice(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) {
        var access = new PreviewAccess(store, dev.copperbench.tracks.VersionTrackCatalog.official(), PreviewCapabilityCatalog.official());
        for (String target : List.of("fabric-26.3", "neoforge-26.3"))
            assertEquals("", access.copyRejection(store.read(id).orElseThrow(), target, root.resolve("copy")));
    }
}
