import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import keyguard


class AdFilterTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.apk = Path(tmp.name) / "original test.apk"
        self.apk.write_bytes(b"abc")

    @patch("keyguard.download")
    def test_wrong_apk(self, download):
        with self.assertRaises(ValueError):
            keyguard.patch(self.apk)
        download.assert_not_called()

    @patch("keyguard.APK_SHA", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    @patch("keyguard.download", side_effect=["tool.jar", "bundle.mpp"])
    @patch("keyguard.subprocess.run")
    def test_exclusive(self, run, download):
        def fake(cmd, check):
            if "patch" in cmd:
                Path(cmd[cmd.index("-o") + 1]).write_bytes(b"output")
        run.side_effect = fake
        output = keyguard.patch(self.apk)
        cmd = run.call_args.args[0]
        self.assertEqual(cmd[cmd.index("patch")+1:cmd.index("--save-original")],
                         ["--exclusive", "-p", "bundle.mpp", "-e", "Feed filter"])
        self.assertEqual(output.read_bytes(), b"output")
        self.assertEqual(self.apk.read_bytes(), b"abc")
        with self.assertRaises(FileExistsError):
            keyguard.patch(self.apk)
