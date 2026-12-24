from __future__ import annotations

import hashlib
import importlib.util
import json
import platform
from pathlib import Path
import tempfile
import unittest


MODULE_PATH = Path(__file__).with_name("canjian_security_agent_client.py")
SPEC = importlib.util.spec_from_file_location("canjian_security_agent_client_under_test", MODULE_PATH)
dc = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(dc)


def task(command: str, *, confirmed: bool = True, mode: str = "AUTHORIZED_RED_TEAM") -> dict:
    params = {
        "authorizationMode": mode,
        "authorizationConfirmed": confirmed,
        "authorizationRef": "AUTH-QA-SHELL",
        "authorizedScope": "qa-client-node",
        "runId": 99,
        "runCode": "RUN-QA-SHELL",
        "command": command,
        "commandSha256": hashlib.sha256(command.encode()).hexdigest().upper(),
        "shell": "POWERSHELL" if platform.system().upper() == "WINDOWS" else "BASH",
        "cwd": "",
        "stdin": "",
        "stdinSha256": hashlib.sha256(b"").hexdigest().upper(),
        "timeoutSeconds": 20,
        "outputLimitBytes": 8192,
        "justification": "authorized QA",
    }
    return {"actionType": "AUTHORIZED_SHELL", "paramsJson": json.dumps(params)}


class AuthorizedShellClientTests(unittest.TestCase):
    def test_authorized_arbitrary_command_executes_and_returns_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "shell-proof.txt"
            if platform.system().upper() == "WINDOWS":
                escaped = str(target).replace("'", "''")
                command = f"Set-Content -LiteralPath '{escaped}' -Value 'SHELL_WRITE_OK'; Get-Content -LiteralPath '{escaped}'"
            else:
                escaped = str(target).replace("'", "'\\''")
                command = f"printf 'SHELL_WRITE_OK' > '{escaped}'; cat '{escaped}'"
            result = dc.execute_allowlisted_task(task(command), envelope_verified=True)
            self.assertTrue(result["success"], result)
            self.assertEqual(result["data"]["exitCode"], 0)
            self.assertIn("SHELL_WRITE_OK", result["data"]["stdout"])
            self.assertEqual(result["data"]["commandSha256"], hashlib.sha256(command.encode()).hexdigest().upper())
            self.assertEqual(target.read_text().strip(), "SHELL_WRITE_OK")

    def test_missing_authorization_envelope_rejects_before_execution(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "must-not-exist.txt"
            command = f"echo SHOULD_NOT_RUN > {target}"
            result = dc.execute_allowlisted_task(task(command, confirmed=False), envelope_verified=True)
            self.assertFalse(result["success"])
            self.assertTrue(result["data"]["rejected"])
            self.assertFalse(target.exists())

    def test_legacy_exec_shell_name_remains_rejected(self):
        result = dc.execute_allowlisted_task({"actionType": "EXEC_SHELL", "cmd": "whoami"})
        self.assertFalse(result["success"])
        self.assertTrue(result["data"]["rejected"])


if __name__ == "__main__":
    unittest.main()
