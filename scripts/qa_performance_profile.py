#!/usr/bin/env python3
"""Reproducible read-only latency profile for authenticated platform endpoints."""

import argparse
import json
import statistics
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


def request(base, method, path, token=None, body=None, timeout=30):
    headers = {"Accept": "application/json"}
    raw_body = None
    if body is not None:
        raw_body = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base.rstrip("/") + path, data=raw_body, headers=headers, method=method)
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as response:
            raw = response.read()
            return response.status, len(raw), (time.perf_counter() - started) * 1000
    except urllib.error.HTTPError as error:
        raw = error.read()
        return error.code, len(raw), (time.perf_counter() - started) * 1000


def percentile(values, fraction):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(len(ordered) * fraction))]


def summarize(rows, wall_seconds):
    latencies = [row[2] for row in rows]
    return {
        "requests": len(rows),
        "http200": sum(1 for row in rows if row[0] == 200),
        "bytesMin": min(row[1] for row in rows),
        "bytesMax": max(row[1] for row in rows),
        "p50Ms": round(statistics.median(latencies), 2),
        "p95Ms": round(percentile(latencies, 0.95), 2),
        "maxMs": round(max(latencies), 2),
        "throughputRps": round(len(rows) / max(wall_seconds, 0.001), 2),
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:18080")
    parser.add_argument("--username", default="admin")
    parser.add_argument("--password", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--requests", type=int, default=40)
    parser.add_argument("--workers", type=int, default=8)
    args = parser.parse_args()

    status, _, _ = request(args.base, "POST", "/api/auth/login", body={
        "username": args.username, "password": args.password
    })
    if status != 200:
        raise SystemExit(f"login failed: HTTP {status}")
    req = urllib.request.Request(
        args.base.rstrip("/") + "/api/auth/login",
        data=json.dumps({"username": args.username, "password": args.password}).encode("utf-8"),
        headers={"Content-Type": "application/json", "Accept": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as response:
        token = json.loads(response.read())["token"]

    endpoints = [
        "/api/dashboard/overview",
        "/api/runs",
        "/api/findings",
        "/api/skill/agents",
        "/api/settings/mcp",
    ]
    result = {
        "capturedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "base": args.base,
        "requestsPerProfile": args.requests,
        "workers": args.workers,
        "profiles": {},
    }

    for path in endpoints:
        request(args.base, "GET", path, token=token)
        started = time.perf_counter()
        with ThreadPoolExecutor(max_workers=args.workers) as pool:
            rows = list(pool.map(lambda _: request(args.base, "GET", path, token=token), range(args.requests)))
        result["profiles"][path] = summarize(rows, time.perf_counter() - started)

    started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        rows = list(pool.map(
            lambda index: request(args.base, "GET", endpoints[index % len(endpoints)], token=token),
            range(args.requests),
        ))
    result["mixed"] = summarize(rows, time.perf_counter() - started)
    result["allPassed"] = all(
        profile["http200"] == profile["requests"] for profile in [*result["profiles"].values(), result["mixed"]]
    )
    Path(args.output).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
