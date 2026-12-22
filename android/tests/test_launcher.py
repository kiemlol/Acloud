"""Check that a background launch cannot pass a long timer slack to JVM threads."""
import ctypes
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class LauncherTest(unittest.TestCase):
    def test_timer_slack_before_jli(self):
        root = Path(__file__).resolve().parents[1]
        with tempfile.TemporaryDirectory(dir=root / "build") as folder:
            work = Path(folder)
            (work / "lib").mkdir()
            stub = work / "jli.c"
            stub.write_text('''
#include <sys/prctl.h>
int JLI_Launch(void) {
    return prctl(PR_GET_TIMERSLACK, 0UL, 0UL, 0UL, 0UL) == 50000 ? 0 : 70;
}
''')
            subprocess.run(["cc", "-shared", "-fPIC", str(stub), "-o", str(work / "lib/libjli.so")], check=True)
            subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", str(root / "native/launcher.c"),
                            "-ldl", "-o", str(work / "launcher")], check=True)

            def background_slack():
                if ctypes.CDLL(None).prctl(29, 40000000, 0, 0, 0) != 0:
                    raise RuntimeError("Cannot reproduce inherited timer slack")

            subprocess.run([str(work / "launcher")], env={**os.environ, "JAVA_HOME": str(work)},
                           preexec_fn=background_slack, check=True)


if __name__ == "__main__":
    unittest.main()
