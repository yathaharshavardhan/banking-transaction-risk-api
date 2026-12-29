"""Read-only checks for the protected release candidate and the public website."""
import argparse
import json
import subprocess
import time
from urllib.parse import urlsplit

parser = argparse.ArgumentParser()
parser.add_argument("origin", help="HTTPS URL of the deployment or public site")
parser.add_argument("--protected", action="store_true", help="Use the linked project's authenticated Vercel CLI")
args = parser.parse_args()
origin = args.origin.rstrip("/")
url = urlsplit(origin)
if url.scheme != "https" or not url.hostname or url.username or url.password or url.query or url.fragment or url.path:
    parser.error("Supply the site's HTTPS origin only")


def check(path, expected=200):
    command = ["vercel", "curl", origin + path, "--"] if args.protected else ["curl", origin + path]
    command += ["--silent", "--show-error", "--max-time", "55", "--write-out", "\\n%{http_code}"]
    attempts = 1 if path == "/actuator/health" else 3
    for attempt in range(attempts):
        result = subprocess.run(command, capture_output=True, text=True, timeout=80)
        body, _, status = result.stdout.rpartition("\n")
        if result.returncode == 0 and status == str(expected):
            print(path, status, flush=True)
            return body
        if status not in ("500", "502", "503", "504") or attempt == attempts - 1:
            raise SystemExit(f"{path} expected {expected}, got {status or 'request failure'}")
        time.sleep(3)


def require(condition, description):
    if not condition:
        raise SystemExit("Release check failed: " + description)


for path in ["/actuator/health/readiness", "/actuator/health"]:
    require(json.loads(check(path)).get("status") == "UP", path)
config = json.loads(check("/app/config"))
for key, expected in {"emailVerification": True, "passwordReset": True, "verificationInbox": False,
                      "demoFunding": False}.items():
    require(config.get(key) is expected, key)
home = check("/")
for path in ["/privacy.html", "/terms.html", "/favicon.svg", "/assets/ledger.js", "/assets/ledger.css"]:
    require('"' + path + '"' in home, path + " link")
    asset = check(path)
    require("made with ai" not in asset.lower(), path + " branding")
    if path == "/favicon.svg":
        require("<svg" in asset, "favicon")
    if path == "/privacy.html":
        require("Sydney, Australia" in asset and "Gmail" in asset, "hosting and email disclosures")
    if path.endswith(".html"):
        require("mailto:" in asset and "<h1" in asset, path + " contact and heading")
require("data-auth-form" in home and "data-change-password" in home, "auth and security forms")
require("made with ai" not in home.lower(), "home branding")
check("/api/auth/me", 401)
check("/api/accounts/me", 401)
check("/api/admin/risk/alerts", 401)
print("Release checks passed", origin)
