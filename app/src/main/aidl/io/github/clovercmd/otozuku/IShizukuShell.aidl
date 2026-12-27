package io.github.clovercmd.otozuku;

/**
 * Privileged shell executed inside the Shizuku UserService process
 * (shell UID 2000 via ADB, or root UID 0 when Shizuku runs as root).
 */
interface IShizukuShell {
    /** Runs a command, returns "exitCode\ncombinedOutput". */
    String execute(String command) = 1;

    /** Required by Shizuku: transaction 16777114 in AIDL. */
    void destroy() = 16777114;
}
