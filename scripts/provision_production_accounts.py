#!/usr/bin/env python3
"""Rotate the administrator credential and provision two explicitly named USER accounts."""

import argparse
import json
import os
import re
import secrets
import string
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


USERNAME_PATTERN = re.compile(r"^[A-Za-z0-9_.-]{3,40}$")


def request(base, method, path, token=None, body=None):
    headers = {"Accept": "application/json"}
    data = None
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base.rstrip("/") + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            raw = response.read()
            return response.status, json.loads(raw or b"{}")
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            parsed = json.loads(raw or b"{}")
        except Exception:
            parsed = {"raw": raw.decode("utf-8", errors="replace")}
        return error.code, parsed


def random_password():
    alphabet = string.ascii_letters + string.digits + "!@#$%^&*_-+="
    while True:
        value = "Da9!" + "".join(secrets.choice(alphabet) for _ in range(28))
        if any(ch.islower() for ch in value) and any(ch.isupper() for ch in value):
            return value


def login(base, username, password):
    status, body = request(base, "POST", "/api/auth/login", body={
        "username": username, "password": password
    })
    if status != 200 or not isinstance(body, dict) or not body.get("token"):
        raise RuntimeError(f"login failed for {username}: HTTP {status}")
    return body["token"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument("--user-a", required=True, help="first USER account name")
    parser.add_argument("--user-a-display", required=True, help="first USER display name")
    parser.add_argument("--user-b", required=True, help="second USER account name")
    parser.add_argument("--user-b-display", required=True, help="second USER display name")
    parser.add_argument("--credentials-output", required=True)
    parser.add_argument("--token-output", required=True)
    parser.add_argument("--summary-output", required=True)
    parser.add_argument("--confirm", action="store_true")
    args = parser.parse_args()
    if not args.confirm:
        raise SystemExit("refusing account mutation without --confirm")
    parsed = urllib.parse.urlsplit(args.base)
    if parsed.hostname not in {"127.0.0.1", "localhost", "::1"}:
        raise SystemExit("production account provisioning is restricted to a loopback management endpoint")

    user_a = args.user_a.strip().lower()
    user_b = args.user_b.strip().lower()
    display_a = args.user_a_display.strip()
    display_b = args.user_b_display.strip()
    if not USERNAME_PATTERN.fullmatch(user_a) or not USERNAME_PATTERN.fullmatch(user_b):
        raise SystemExit("USER account names must match ^[A-Za-z0-9_.-]{3,40}$")
    if "admin" in {user_a, user_b}:
        raise SystemExit("USER account names must not be admin")
    if user_a == user_b:
        raise SystemExit("the two USER account names must be different")
    if not display_a or not display_b:
        raise SystemExit("USER display names must not be blank")
    provision_targets = ((user_a, display_a), (user_b, display_b))

    current_admin_password = os.environ.get("DUOAGENT_ADMIN_PASS", "")
    if not current_admin_password:
        raise SystemExit("DUOAGENT_ADMIN_PASS is required")
    admin_token = login(args.base, "admin", current_admin_password)
    status, users = request(args.base, "GET", "/api/auth/users", token=admin_token)
    if status != 200 or not isinstance(users, list):
        raise RuntimeError(f"cannot list users: HTTP {status}")
    by_name = {row["username"].lower(): row for row in users}

    generated = {
        "admin": random_password(),
        user_a: random_password(),
        user_b: random_password(),
    }
    provisioned = []
    for username, display_name in provision_targets:
        payload = {
            "displayName": display_name,
            "role": "USER",
            "enabled": True,
            "unlock": True,
            "newPassword": generated[username],
        }
        if username in by_name:
            status, body = request(args.base, "PATCH", f"/api/auth/users/{by_name[username]['id']}",
                                   token=admin_token, body=payload)
            operation = "updated"
        else:
            status, body = request(args.base, "POST", "/api/auth/users", token=admin_token, body={
                "username": username,
                "displayName": display_name,
                "password": generated[username],
                "role": "USER",
            })
            operation = "created"
        if status != 200:
            raise RuntimeError(f"cannot provision {username}: HTTP {status} {body}")
        provisioned.append({"username": username, "operation": operation, "role": body.get("role")})

    status, body = request(args.base, "POST", "/api/auth/change-password", token=admin_token, body={
        "currentPassword": current_admin_password,
        "newPassword": generated["admin"],
    })
    if status != 200:
        raise RuntimeError(f"administrator rotation failed: HTTP {status} {body}")

    verified = {}
    tokens = {}
    for username in ("admin", user_a, user_b):
        token = login(args.base, username, generated[username])
        status, me = request(args.base, "GET", "/api/auth/me", token=token)
        expected_role = "ADMIN" if username == "admin" else "USER"
        verified[username] = status == 200 and me.get("username") == username and me.get("role") == expected_role
        tokens[username] = token
    if not all(verified.values()):
        raise RuntimeError(f"credential verification failed: {verified}")

    credentials = {
        "createdAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "accounts": [
            {"username": "admin", "role": "ADMIN", "password": generated["admin"]},
            {"username": user_a, "displayName": display_a, "role": "USER", "password": generated[user_a]},
            {"username": user_b, "displayName": display_b, "role": "USER", "password": generated[user_b]},
        ],
        "warning": "Restricted local credential file. Do not copy into reports or source control.",
    }
    Path(args.credentials_output).write_text(json.dumps(credentials, ensure_ascii=False, indent=2), encoding="utf-8")
    Path(args.token_output).write_text(tokens["admin"], encoding="utf-8")
    summary = {
        "capturedAt": credentials["createdAt"],
        "base": args.base,
        "provisioned": provisioned,
        "adminPasswordRotated": True,
        "verified": verified,
        "credentialsOutput": args.credentials_output,
        "tokenOutput": args.token_output,
        "secretsIncludedInSummary": False,
    }
    Path(args.summary_output).write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
