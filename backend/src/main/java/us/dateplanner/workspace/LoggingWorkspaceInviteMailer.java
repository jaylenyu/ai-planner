package us.dateplanner.workspace;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Fallback until the email module provides its own bean (mark that one @Primary): does not send anything. */
@Component
class LoggingWorkspaceInviteMailer implements WorkspaceInviteMailer {

    private static final Logger log = LoggerFactory.getLogger(LoggingWorkspaceInviteMailer.class);

    @Override
    public void sendWorkspaceInvite(String to, String workspaceName, String inviteUrl) {
        log.warn("Workspace invite email is not wired to the email module yet (to={}, workspace={})", to, workspaceName);
    }
}
