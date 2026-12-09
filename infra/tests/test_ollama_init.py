"""Docker initialization tests. Run from the repository root with Docker available.

python -m unittest discover -s infra/tests -v
"""

import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest


ROOT = Path(__file__).resolve().parents[2]


class OllamaInitializationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Read the real Compose command using example settings, not real secrets.
        result = subprocess.run(
            ["docker", "compose", "--env-file", ".env.example", "config", "--format", "json"],
            cwd=ROOT, capture_output=True, text=True, check=True,
        )
        config = json.loads(result.stdout)
        cls.service = config["services"]["ollama-init"]

    def run_init(self, ready="", fail=""):
        with TemporaryDirectory() as directory:
            path = Path(directory)
            # Replace just the model CLI; execute the actual Compose shell logic.
            (path / "ollama").write_text(
                '#!/bin/sh\n'
                'echo "$1 $2" >> /test-bin/calls\n'
                'if [ "$1" = show ]; then\n'
                '  case ",$READY_MODELS," in *",$2,"*) exit 0;; *) exit 1;; esac\n'
                'fi\n'
                'if [ "$1" = pull ]; then\n'
                '  [ "$2" != "$FAIL_MODEL" ]\n'
                '  exit $?\n'
                'fi\n'
                'exit 2\n', encoding="utf-8", newline="\n",
            )
            # Docker bind permissions differ between platforms; invoke via sh wrapper.
            command = (
                'mkdir -p /test-cli; cp /test-bin/ollama /test-cli/ollama; '
                'chmod +x /test-cli/ollama; export PATH=/test-cli:$PATH; '
                + self.service["command"][0].replace("$$", "$")
            )
            result = subprocess.run(
                ["docker", "run", "--rm", "--entrypoint", "/bin/sh",
                 "-v", f"{path}:/test-bin", "-e", f"READY_MODELS={ready}",
                 "-e", f"FAIL_MODEL={fail}", "-e", "OLLAMA_EMBEDDING_MODEL=test-embed",
                 "-e", "OLLAMA_CHAT_MODEL=test-chat", self.service["image"], "-ec", command],
                capture_output=True, text=True, timeout=60,
            )
            calls = (path / "calls").read_text(encoding="utf-8").splitlines()
            return result, calls

    def test_downloads_both_missing_models(self):
        result, calls = self.run_init()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(calls, ["show test-embed", "pull test-embed", "show test-chat", "pull test-chat"])

    def test_reuses_models_without_downloading(self):
        result, calls = self.run_init(ready="test-embed,test-chat")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(calls, ["show test-embed", "show test-chat"])

    def test_first_download_failure_stops_before_chat_model(self):
        result, calls = self.run_init(fail="test-embed")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(calls, ["show test-embed", "pull test-embed"])

    def test_second_download_failure_is_not_reported_as_success(self):
        result, calls = self.run_init(ready="test-embed", fail="test-chat")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(calls, ["show test-embed", "show test-chat", "pull test-chat"])


if __name__ == "__main__":
    unittest.main()
