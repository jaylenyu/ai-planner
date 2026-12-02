package us.dateplanner.workspace;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.security.AuthenticatedUser;
import us.dateplanner.workspace.dto.CreateWorkspaceRequest;
import us.dateplanner.workspace.dto.InviteWorkspaceRequest;
import us.dateplanner.workspace.dto.WorkspaceResponse;

@RestController
@RequestMapping("/workspace")
public class WorkspaceController {

    private final WorkspaceService workspaceService;

    public WorkspaceController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    /** Body is optional in practice: the client may POST with no body or {}. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WorkspaceResponse.Mine create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) CreateWorkspaceRequest dto) {
        return workspaceService.create(user.userId(), dto == null ? new CreateWorkspaceRequest(null) : dto);
    }

    @GetMapping("/mine")
    public WorkspaceResponse.Mine getMine(@AuthenticationPrincipal AuthenticatedUser user) {
        return workspaceService.getMine(user.userId());
    }

    @PostMapping("/{id}/invite")
    @ResponseStatus(HttpStatus.CREATED)
    public WorkspaceResponse.Invited invite(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable String id,
            @Valid @RequestBody InviteWorkspaceRequest dto) {
        return workspaceService.invite(user.userId(), id, dto);
    }

    @PostMapping("/join/{token}")
    @ResponseStatus(HttpStatus.CREATED)
    public WorkspaceResponse.Mine join(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String token) {
        return workspaceService.join(user.userId(), token);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> dissolve(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        return workspaceService.dissolve(user.userId(), id);
    }
}
