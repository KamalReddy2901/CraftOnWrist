#!/usr/bin/env python3
"""Send Craft credentials to a connected watch over ADB without echoing them."""
import argparse
import getpass
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import warnings


PACKAGE = "com.craftonwrist"
API_PATTERN = re.compile(r"https://connect\.craft\.do/links?/[A-Za-z0-9_-]+/api/v1/?")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB device ID, such as the watch IP address and debug port")
    args = parser.parse_args()
    android_home = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    adb = shutil.which("adb") or str(android_home / "platform-tools/adb")
    command = [adb] + (["-s", args.serial] if args.serial else [])

    if subprocess.check_output(command + ["get-state"], text=True).strip() != "device":
        sys.exit("Connect the watch with Wireless debugging first.")
    characteristics = subprocess.check_output(command + ["shell", "getprop", "ro.build.characteristics"], text=True)
    if "watch" not in characteristics.strip().split(","):
        sys.exit("Select a Wear OS device with --serial.")
    subprocess.run(command + ["shell", f"run-as {PACKAGE} true"], check=True)

    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        url = getpass.getpass("Craft API URL (hidden): ").strip()
        if not API_PATTERN.fullmatch(url):
            sys.exit("Use the API URL from Craft Connections. It is hosted at https://connect.craft.do.")
        key = getpass.getpass("Craft API key (hidden, Enter if your connection has no key): ").strip()

    payload = json.dumps({"url": url, "token": key}).encode()
    # Write inside the app sandbox and publish the file only after all bytes arrive.
    stage = (
        f"run-as {PACKAGE} sh -c 'umask 077 && mkdir -p files && "
        "cat > files/craft-connection.tmp && mv files/craft-connection.tmp files/craft-connection.import'"
    )
    subprocess.run(command + ["shell", "-T", stage], input=payload, check=True)
    subprocess.run(command + ["shell", "am", "force-stop", PACKAGE], check=True)
    subprocess.run(command + ["shell", "am", "start", "-n", f"{PACKAGE}/.MainActivity"], check=True)
    print("Connection sent. The watch will encrypt it and try to sync. Check the app for task counts or a connection error.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, subprocess.CalledProcessError, getpass.GetPassWarning, EOFError, KeyboardInterrupt):
        sys.exit("Setup stopped. Run from an interactive terminal with the debug APK installed and the watch connected.")
