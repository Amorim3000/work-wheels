#!/usr/bin/env python3
"""Print an access token for a local demo user (stdlib only).

The Authentik provider only allows the authorization_code grant, so this script plays the browser: it drives
the flow executor API (login, then the implicit-consent authorization flow) with a cookie jar, captures the code
from the final redirect (never followed, so the backend's browser callback is not consumed) and exchanges it with PKCE and
the client secret of the confidential client (ADR 0014). Machine access for tests and tooling; local demo use only.

  WW_DEMO_PASSWORD=... WW_OIDC_CLIENT_SECRET=... authentik_token.py [--base http://localhost:3000] [--user ines.duarte]
"""

import argparse
import base64
import hashlib
import http.cookiejar
import json
import os
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request

CLIENT_ID = "work-wheels-api"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default=os.getenv("WW_PUBLIC_URL", "http://localhost:3000"))
    parser.add_argument("--user", default="ines.duarte")
    parser.add_argument("--id-token", action="store_true", help="print the ID token instead of the access token")
    args = parser.parse_args()
    password = os.environ.get("WW_PASSWORD") or os.environ["WW_DEMO_PASSWORD"]
    client_secret = os.environ["WW_OIDC_CLIENT_SECRET"]
    base = args.base.rstrip("/")
    redirect_uri = base + "/login/oauth2/code/authentik"  # the provider's registered redirect URI

    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar), NoRedirect)

    def call(url, data=None, headers=None):
        """Returns (status, headers, body); redirects are never followed."""
        request = urllib.request.Request(urllib.parse.urljoin(base + "/", url), data=data, headers=headers or {})
        try:
            with opener.open(request, timeout=20) as response:
                result = response.status, response.headers, response.read()
        except urllib.error.HTTPError as error:
            result = error.code, error.headers, error.read()
        if os.getenv("AK_DEBUG"):
            print(request.get_method(), url.split("?")[0], result[0], file=sys.stderr)
        return result

    def csrf():
        return {c.name: c.value for c in jar}.get("authentik_csrf", "")

    def flow(slug, query):
        url = f"/api/v3/flows/executor/{slug}/?query={urllib.parse.quote(query)}"
        _, _, body = call(url)
        challenge = json.loads(body)
        for _ in range(12):
            component = challenge.get("component")
            if component == "xak-flow-redirect":
                return challenge["to"]
            if component == "ak-stage-identification":
                answer = {"component": component, "uid_field": args.user}
                if challenge.get("password_fields"):
                    answer["password"] = password
            elif component == "ak-stage-password":
                answer = {"component": component, "password": password}
            else:
                sys.exit(f"unsupported flow stage: {component}")
            headers = {"Content-Type": "application/json", "X-authentik-CSRF": csrf()}
            status, reply, body = call(url, json.dumps(answer).encode(), headers)
            while status in (301, 302, 303):  # an accepted stage redirects to the next challenge
                if not reply["Location"].startswith(("/api/v3/flows/executor/", base + "/api/v3/flows/executor/")):
                    return reply["Location"]  # flow finished: back to the authorization request
                status, reply, body = call(reply["Location"])
            challenge = json.loads(body)
            if challenge.get("response_errors"):
                sys.exit("login refused by Authentik (wrong user or password)")
        sys.exit("flow did not finish")

    verifier = secrets.token_urlsafe(64)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    authorize = "/application/o/authorize/?" + urllib.parse.urlencode(
        {
            "client_id": CLIENT_ID,
            "redirect_uri": redirect_uri,
            "response_type": "code",
            "scope": "openid profile email",
            "state": secrets.token_urlsafe(8),
            "code_challenge": challenge,
            "code_challenge_method": "S256",
        }
    )

    target = authorize
    for _ in range(8):
        status, headers, _ = call(target)
        location = headers.get("Location", "")
        if status not in (301, 302, 303) or not location:
            sys.exit(f"unexpected response {status} from {target.split('?')[0]}")
        if location.startswith(redirect_uri):
            code = urllib.parse.parse_qs(urllib.parse.urlparse(location).query).get("code", [None])[0]
            break
        parsed = urllib.parse.urlparse(location)
        if parsed.path.startswith("/if/flow/"):
            target = flow(parsed.path.split("/")[3], parsed.query)
        else:
            target = location
    else:
        sys.exit("authorization did not return a code")
    if not code:
        sys.exit("no code in redirect")

    form = urllib.parse.urlencode(
        {
            "grant_type": "authorization_code",
            "code": code,
            "redirect_uri": redirect_uri,
            "client_id": CLIENT_ID,
            "client_secret": client_secret,
            "code_verifier": verifier,
        }
    ).encode()
    status, _, body = call("/application/o/token/", form, {"Content-Type": "application/x-www-form-urlencoded"})
    if status != 200:
        sys.exit(f"token endpoint answered {status}")
    print(json.loads(body)["id_token" if args.id_token else "access_token"])


if __name__ == "__main__":
    main()
