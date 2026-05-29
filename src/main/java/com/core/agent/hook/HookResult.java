package com.core.agent.hook;

/**
 * Result of executing a hook command.
 */
public class HookResult {
    public static final int BLOCK_EXIT_CODE = 2;

    private final int exitCode;
    private final String stdout;
    private final String stderr;

    public HookResult(int exitCode, String stdout, String stderr) {
        this.exitCode = exitCode;
        this.stdout = stdout;
        this.stderr = stderr;
    }

    public int getExitCode() { return exitCode; }
    public String getStdout() { return stdout; }
    public String getStderr() { return stderr; }

    /** Exit code 2 means the hook wants to block the action */
    public boolean isBlocking() { return exitCode == BLOCK_EXIT_CODE; }

    public String getBlockMessage() {
        return stderr != null && !stderr.isBlank() ? stderr : "Blocked by hook (exit code 2)";
    }
}
