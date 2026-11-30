package us.dateplanner.workspace;

/** Port to the email module: EmailService.sendWorkspaceInvite(to, workspaceName, inviteUrl). */
public interface WorkspaceInviteMailer {

    void sendWorkspaceInvite(String to, String workspaceName, String inviteUrl);
}
