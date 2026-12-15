package dev.arnold.ahorroextremo;

/** Runs inside the Shizuku process with the shell (adb) identity. */
interface IShellService {
    void destroy() = 16777114;
    /** Runs a shell command. Returns "exitCode\noutput". */
    String exec(String command) = 1;
}
