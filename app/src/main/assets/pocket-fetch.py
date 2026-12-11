import argparse
import ctypes
import errno
import hashlib
import os
from pathlib import Path
import shutil
import ssl
import sys
import tempfile
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, HTTPSHandler, Request, build_opener

LIMIT = 64 * 1024 * 1024

def require_https(url):
    parsed = urlsplit(url)
    if parsed.scheme.lower() != "https" or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("Only HTTPS URLs without embedded credentials are accepted.")
    return url

class SecureRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return super().redirect_request(req, fp, code, msg, headers, require_https(newurl))

def publish_no_replace(source, destination):
    # Android can deny hard links even for app-owned files; use the kernel's
    # no-replace rename when exposed. Fall back to exclusive creation only on
    # platforms that do not provide the operation.
    try:
        rename = ctypes.CDLL(None, use_errno=True).renameat2
    except AttributeError:
        rename = None
    if rename is not None:
        rename.argtypes = (ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint)
        rename.restype = ctypes.c_int
        if rename(-100, os.fsencode(source), -100, os.fsencode(destination), 1) == 0:
            return
        code = ctypes.get_errno()
        if code not in {errno.ENOSYS, errno.EINVAL, errno.EOPNOTSUPP}:
            raise OSError(code, os.strerror(code), destination)
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
    fd = os.open(destination, flags, 0o600)
    try:
        with os.fdopen(fd, "wb") as target, open(source, "rb") as original:
            shutil.copyfileobj(original, target)
            target.flush()
            os.fsync(target.fileno())
    except BaseException:
        try:
            os.unlink(destination)
        except OSError:
            pass
        raise

def fetch(url, output, expected=None):
    url = require_https(url)
    if expected is not None and (len(expected) != 64 or not all(c in "0123456789abcdefABCDEF" for c in expected)):
        raise ValueError("SHA-256 must contain 64 hexadecimal characters.")
    dest = Path(output)
    if not dest.parent.is_dir() or os.path.lexists(dest):
        raise FileExistsError("Output directory is missing or the output path already exists.")
    opener = build_opener(SecureRedirect(), HTTPSHandler(context=ssl.create_default_context()))
    digest = hashlib.sha256()
    total = 0
    scratch = None
    try:
        with opener.open(Request(url, headers={"User-Agent": "Antigravity-Pocket/0.4"}), timeout=20) as response:
            require_https(response.geturl())
            if response.status != 200:
                raise OSError(f"Unexpected HTTP status: {response.status}")
            with tempfile.NamedTemporaryFile(dir=dest.parent, prefix=".pocket-fetch-", delete=False) as temp:
                scratch = temp.name
                while chunk := response.read(65536):
                    total += len(chunk)
                    if total > LIMIT:
                        raise OSError("Download exceeds the 64 MiB limit.")
                    digest.update(chunk)
                    temp.write(chunk)
                temp.flush()
                os.fsync(temp.fileno())
        actual = digest.hexdigest()
        if expected is not None and expected.lower() != actual:
            raise ValueError("SHA-256 mismatch; nothing was saved.")
        publish_no_replace(scratch, dest)
        return total, actual
    finally:
        if scratch is not None:
            try:
                os.unlink(scratch)
            except FileNotFoundError:
                pass

def main():
    parser = argparse.ArgumentParser(description="Pocket HTTPS download (no overwrite, 64 MiB max).")
    parser.add_argument("url")
    parser.add_argument("-o", "--output", required=True)
    parser.add_argument("--sha256")
    args = parser.parse_args()
    try:
        length, digest = fetch(args.url, args.output, args.sha256)
        print(f"{length} bytes saved; sha256={digest}")
        return 0
    except (OSError, ValueError) as err:
        print(f"pocket-fetch: {err}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    sys.exit(main())
