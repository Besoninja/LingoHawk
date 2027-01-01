#!/usr/bin/env python3
"""Checks, without downloading them, that the voice pack's files are still served unchanged.

The publisher replaced a file once. The app would refuse it, but new users could not
install voice input. Reads the address, sizes and checksums from the source, and needs internet.
"""
import pathlib
import re
import sys
import urllib.request

SOURCE = "core/speech-sherpa/src/main/kotlin/app/unilingo/core/speech/sherpa/ParakeetVoicePack.kt"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def head(url, follow):
    opener = urllib.request.build_opener() if follow else urllib.request.build_opener(NoRedirect)
    try:
        return opener.open(urllib.request.Request(url, method="HEAD"), timeout=30).headers
    except urllib.error.HTTPError as e:
        if 300 <= e.code < 400:
            return e.headers
        raise


text = (pathlib.Path(__file__).resolve().parent.parent / SOURCE).read_text()
base = re.search(r'BASE_URL =\s*"([^"]+)"', text).group(1)
files = re.findall(r'ModelFile\("([^"]+)", ([\d_]+), "([0-9a-f]{64})"\)', text)
failed = len(files) != 4
for name, size, sha in files:
    size = int(size.replace("_", ""))
    served = int(head(base + name, True)["Content-Length"])
    # Hugging Face names large files by their SHA-256; small ones are fixed by the commit in the address.
    etag = (head(base + name, False)["X-Linked-Etag"] or "").strip('"')
    ok = served == size and (len(etag) != 64 or etag == sha)
    failed |= not ok
    print("ok  " if ok else "BAD ", name, served, etag[:12])
sys.exit(failed)
