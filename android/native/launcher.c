// Android executes this PIE from the APK's read-only native library directory.
// Use the JLI entrypoint of the verified Android OpenJDK distribution.
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/prctl.h>

typedef int (*launch_fn)(int, char **, int, const char **, int, const char **,
                         const char *, const char *, const char *, const char *,
                         unsigned char, unsigned char, unsigned char, int);

int main(int argc, char **argv) {
    // Android can give the launching thread a large timer slack while the UI
    // is in the background. Linux children inherit it, including JVM threads.
    // Paper parks until the next 50 ms tick. Coalescing those waits can lower TPS
    // even when the server thread is idle. Restore the normal Linux 50 us slack.
    if (prctl(PR_SET_TIMERSLACK, 50000UL, 0UL, 0UL, 0UL) != 0)
        perror("Acloud: cannot restore JVM timer slack");
    const char *home = getenv("JAVA_HOME");
    if (!home || home[0] != '/') return 2;
    char path[4096];
    if (snprintf(path, sizeof(path), "%s/lib/libjli.so", home) >= (int)sizeof(path)) return 2;
    void *lib = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    launch_fn launch = lib ? (launch_fn)dlsym(lib, "JLI_Launch") : NULL;
    if (!launch) {
        fprintf(stderr, "OpenJDK launcher: %s\n", dlerror());
        return 3;
    }
    return launch(argc, argv, 0, NULL, 0, NULL, "21.0.13.1", "21", "java", "java", 0, 1, 0, 0);
}
