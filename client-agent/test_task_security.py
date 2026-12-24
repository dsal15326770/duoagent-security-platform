from __future__ import annotations

import hashlib
import hmac
import importlib.util
import io
import json
import os
import platform
from pathlib import Path
import sys
import tempfile
import time
import unittest
from unittest import mock


MODULE_PATH = Path(__file__).with_name("canjian_security_agent_client.py")
SPEC = importlib.util.spec_from_file_location("canjian_security_agent_client_task_security", MODULE_PATH)
dc = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(dc)

SECRET = "b" * 64
NODE_ID = "node-security-test"


def signed_task(task_id="NTASK-SEC-001", action="HEALTH_CHECK", params_json="{}", now=None):
    issued = int(time.time()) if now is None else int(now)
    expires = issued + 300
    nonce = "12" * 16
    params_hash = hashlib.sha256(params_json.encode("utf-8")).hexdigest()
    canonical = f"{NODE_ID}\n{task_id}\n{action}\n{issued}\n{expires}\n{nonce}\n{params_hash}"
    signature = hmac.new(SECRET.encode(), canonical.encode(), hashlib.sha256).hexdigest()
    return {
        "nodeId": NODE_ID,
        "taskId": task_id,
        "actionType": action,
        "paramsJson": params_json,
        "issuedAtEpoch": issued,
        "expiresAtEpoch": expires,
        "envelopeNonce": nonce,
        "taskSignature": signature,
    }


class TaskEnvelopeSecurityTests(unittest.TestCase):
    def test_secret_environment_rename_keeps_legacy_fallback_and_new_precedence(self):
        with mock.patch.dict(os.environ, {"DUOAGENT_NODE_SECRET": "a" * 64}, clear=True):
            self.assertEqual("a" * 64, dc.load_node_secret())
        with mock.patch.dict(
            os.environ,
            {"CANJIAN_NODE_SECRET": "b" * 64, "DUOAGENT_NODE_SECRET": "a" * 64},
            clear=True,
        ):
            self.assertEqual("b" * 64, dc.load_node_secret())

    def test_default_state_file_atomically_migrates_legacy_replay_journal(self):
        with tempfile.TemporaryDirectory() as tmp:
            legacy_dir = Path(tmp) / ".duoagent"
            legacy_dir.mkdir()
            legacy_state = legacy_dir / f"task-replay-{NODE_ID}.json"
            legacy_state.write_text(
                json.dumps({"version": 1, "consumed": []}),
                encoding="utf-8",
            )
            with mock.patch.object(dc.os.path, "expanduser", return_value=tmp):
                migrated = Path(dc.default_state_file(NODE_ID))
            self.assertEqual(Path(tmp) / ".canjian-multi-agent-security-platform" / legacy_state.name, migrated)
            self.assertTrue(migrated.is_file())
            self.assertEqual(legacy_state.read_bytes(), migrated.read_bytes())
            dc.ReplayJournal(str(migrated))

    def test_unsigned_task_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            journal = dc.ReplayJournal(str(Path(tmp) / "state.json"))
            with self.assertRaisesRegex(ValueError, "signature"):
                dc.verify_and_reserve_task({
                    "nodeId": NODE_ID,
                    "taskId": "NTASK-SEC-001",
                    "actionType": "HEALTH_CHECK",
                    "paramsJson": "{}",
                    "issuedAtEpoch": int(time.time()),
                    "expiresAtEpoch": int(time.time()) + 300,
                    "envelopeNonce": "12" * 16,
                }, NODE_ID, SECRET, journal)

    def test_signed_task_replay_is_rejected_after_journal_reload(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = str(Path(tmp) / "state.json")
            task = signed_task()
            dc.verify_and_reserve_task(task, NODE_ID, SECRET, dc.ReplayJournal(state))
            reloaded = dc.ReplayJournal(state)
            with self.assertRaisesRegex(ValueError, "replay"):
                dc.verify_and_reserve_task(task, NODE_ID, SECRET, reloaded)

    def test_authorized_shell_output_is_bounded_while_total_is_recorded(self):
        with tempfile.TemporaryDirectory() as tmp:
            if platform.system().upper() == "WINDOWS":
                py = str(Path(sys.executable)).replace("'", "''")
                command = f"& '{py}' -c \"import sys;sys.stdout.write('A'*2000000)\""
                shell = "POWERSHELL"
            else:
                py = str(Path(sys.executable)).replace("'", "'\\''")
                command = f"'{py}' -c \"import sys;sys.stdout.write('A'*2000000)\""
                shell = "BASH"
            params = {
                "authorizationMode": "AUTHORIZED_RED_TEAM",
                "authorizationConfirmed": True,
                "authorizationRef": "AUTH-OUTPUT-BOUND",
                "authorizedScope": "local-client-test",
                "runId": 1,
                "command": command,
                "commandSha256": hashlib.sha256(command.encode()).hexdigest().upper(),
                "stdin": "",
                "stdinSha256": hashlib.sha256(b"").hexdigest().upper(),
                "shell": shell,
                "cwd": tmp,
                "timeoutSeconds": 20,
                "outputLimitBytes": 4096,
            }
            result = dc.execute_allowlisted_task(
                {"actionType": "AUTHORIZED_SHELL", "paramsJson": json.dumps(params)},
                envelope_verified=True,
            )
            self.assertTrue(result["success"], result)
            self.assertTrue(result["data"]["truncated"])
            self.assertGreaterEqual(result["data"]["outputBytes"], 2_000_000)
            kept = len(result["data"]["stdout"].encode()) + len(result["data"]["stderr"].encode())
            self.assertLessEqual(kept, 4096)

    def test_http_response_reader_rejects_over_one_megabyte(self):
        with self.assertRaisesRegex(ValueError, "exceeds"):
            dc._read_http_response(io.BytesIO(b"A" * (dc.MAX_HTTP_RESPONSE_BYTES + 1)))

    def test_remote_plain_http_requires_explicit_opt_in(self):
        with self.assertRaisesRegex(ValueError, "allow-insecure-http"):
            dc.validate_server_url("http://192.0.2.10:18080")
        self.assertEqual(
            "http://192.0.2.10:18080",
            dc.validate_server_url("http://192.0.2.10:18080", allow_insecure_http=True),
        )


if __name__ == "__main__":
    unittest.main()
