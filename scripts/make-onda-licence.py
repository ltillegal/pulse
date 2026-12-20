#!/usr/bin/env python3
"""Issue an OndaPlayer Full licence key.

Uses the same seller RSA key as the existing products. The resulting code is
verified offline by the Android app with the public key; the private key never
leaves the seller machine.

Usage:
  scripts/make-onda-licence.py --email buyer@example.com
  scripts/make-onda-licence.py --email buyer@example.com --issued 2026-12-18
"""

import argparse
import base64
import datetime
import hashlib
import os
import re
import sys

BLOCK_BYTES = 256
DEFAULT_PRIVATE = os.path.expanduser("~/.config/ludensscope-seller/private.txt")


def load_private(path: str):
    info = os.stat(path)
    if info.st_uid != os.geteuid():
        sys.exit("private key is not owned by the current user")
    if info.st_mode & 0o077:
        sys.exit("private key is accessible by others: run chmod 600 on it")
    with open(path, "r", encoding="utf-8") as handle:
        text = handle.read().strip()
    if "," not in text:
        sys.exit("private key must be a JUCE RSAKey string: d_hex,n_hex")
    d_hex, n_hex = text.split(",", 1)
    return int(d_hex, 16), int(n_hex, 16)


def make_key(private_path: str, email: str, issued: str) -> str:
    d, n = load_private(private_path)

    payload = f"OndaPlayer|FULL|{email.strip()}|{issued.strip()}"
    payload_bytes = payload.encode("utf-8")

    block = b"\x01" + hashlib.sha256(payload_bytes).digest()
    block = block + b"\x00" * (BLOCK_BYTES - len(block))

    # JUCE BigInteger::loadFromMemoryBlock() reads little-endian bytes.
    signature = pow(int.from_bytes(block, "little"), d, n)
    signature_bytes = signature.to_bytes(BLOCK_BYTES, "little")

    return "LS1|" + base64.b64encode(payload_bytes).decode() + "|" + \
           base64.b64encode(signature_bytes).decode()


def main() -> int:
    parser = argparse.ArgumentParser(description="Issue an OndaPlayer Full licence key")
    parser.add_argument("--email", required=True, help="buyer email")
    parser.add_argument("--private", default=DEFAULT_PRIVATE, help="seller private key file")
    parser.add_argument("--issued", default=datetime.date.today().isoformat(),
                        help="issue date (YYYY-MM-DD), defaults to today")
    args = parser.parse_args()

    if not os.path.exists(args.private):
        sys.exit(f"private key not found: {args.private}")
    if not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", args.email):
        sys.exit("email does not look right")
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", args.issued):
        sys.exit("--issued must be YYYY-MM-DD")
    try:
        datetime.date.fromisoformat(args.issued)
    except ValueError:
        sys.exit("--issued is not a valid calendar date")

    print(make_key(args.private, args.email, args.issued))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
