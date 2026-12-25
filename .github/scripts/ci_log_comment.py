#!/usr/bin/env python3
"""Post a CI log excerpt as a commit comment via the GitHub API.

Used because this project's build environment cannot download Actions
logs/artifacts directly; commit comments are readable via api.github.com.
Usage: ci_log_comment.py <log-path> <label>
"""
import json
import os
import subprocess
import sys
from pathlib import Path


def main() -> int:
    if len(sys.argv) < 3:
        print("usage: ci_log_comment.py <log-path> <label>")
        return 2
    log_path, label = sys.argv[1], sys.argv[2]
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN", "")
    repo = os.environ.get("GITHUB_REPOSITORY", "")
    sha = os.environ.get("GITHUB_SHA", "")
    if not token or not repo or not sha:
        print("missing GH_TOKEN/GITHUB_REPOSITORY/GITHUB_SHA")
        return 1

    path = Path(log_path)
    text = path.read_text(errors="replace") if path.exists() else "(log file missing)"
    lines = text.splitlines()

    if "BUILD SUCCESSFUL" in text or "SMOKE_OK" in text:
        body = f"AETHER CI [{label}] sha {sha[:7]}: **OK**"
    else:
        markers = ("e: ", "error:", "error ", "FAILED", "Execution failed",
                   "What went wrong", "Unresolved reference", "Caused by:",
                   "FATAL EXCEPTION", "AndroidRuntime", "SMOKE_FAIL",
                   "APP PROCESS NOT RUNNING")
        errors = [l for l in lines if any(m in l for m in markers)]
        excerpt = "\n".join(errors[:140]) if errors else "\n".join(lines[-50:])
        tail = "\n".join(lines[-35:])
        body = (
            f"AETHER CI [{label}] sha {sha[:7]}: excerpt\n\n"
            f"**Errors:**\n```\n{excerpt[:9000]}\n```\n\n"
            f"**Tail:**\n```\n{tail[:3500]}\n```"
        )

    payload = json.dumps({"body": body[:60000]})
    url = f"https://api.github.com/repos/{repo}/commits/{sha}/comments"
    req = subprocess.run(
        ["curl", "-sS", "-X", "POST",
         "-H", f"Authorization: Bearer {token}",
         "-H", "Accept: application/vnd.github+json",
         "-H", "X-GitHub-Api-Version: 2022-11-28",
         "-d", payload, url],
        capture_output=True, text=True, timeout=60,
    )
    print("comment POST stdout:", req.stdout[:400])
    print("comment POST stderr:", req.stderr[:400])
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
