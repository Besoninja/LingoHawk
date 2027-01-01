#!/usr/bin/env python3
"""Security regression check for the merged release manifest.

The merged manifest is what ships: it includes every library's components and permissions, so a
dependency update can silently add an exported component, a permission or a backup path. This
script fails the build when the release manifest or the network security config drifts from the
reviewed state. A change here needs a security review, not just an updated allowlist.

Usage: check-release-manifest.py MERGED_MANIFEST NETWORK_SECURITY_CONFIG
"""
import sys
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"

# Components another app may start or bind, with the permission the caller must hold (None: any
# app). Each entry was reviewed.
ALLOWED_EXPORTED = {
    "app.unilingo.translator.MainActivity": None,
    "androidx.profileinstaller.ProfileInstallReceiver": "android.permission.DUMP",
    # WorkManager (daily clean-up). Only the system and the shell hold these permissions.
    "androidx.work.impl.background.systemjob.SystemJobService": "android.permission.BIND_JOB_SERVICE",
    "androidx.work.impl.diagnostics.DiagnosticsReceiver": "android.permission.DUMP",
}
ALLOWED_PERMISSIONS = {
    # Voice input, asked for when the user first taps the microphone. Speech stays on the phone.
    "android.permission.RECORD_AUDIO",
    # "Suggest the language here", asked for on that tap only. Approximate location, once.
    "android.permission.ACCESS_COARSE_LOCATION",
    # WorkManager, for the daily clean-up of unused languages.
    "android.permission.WAKE_LOCK",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    # Only to download language packs and the voice pack.
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "app.lingohawk.translator.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}

# Components that must not be present: Firebase auto-initialisation and analytics (the app
# has neither).
FORBIDDEN_COMPONENTS = {
    "com.google.firebase.provider.FirebaseInitProvider",
    "com.google.android.gms.measurement.AppMeasurementReceiver",
    "com.google.android.gms.measurement.AppMeasurementService",
    "com.google.android.gms.measurement.AppMeasurementJobService",
}

COMPONENT_TAGS = ("activity", "activity-alias", "service", "receiver", "provider")


def check_manifest(root):
    problems = []
    app = root.find("application")
    if app is None:
        return ["no <application> element"]

    def attr(el, name):
        return el.get(A + name)

    if attr(app, "allowBackup") != "false":
        problems.append('application: android:allowBackup must be "false"')
    if attr(app, "debuggable") == "true":
        problems.append("application: release build is debuggable")
    if attr(app, "usesCleartextTraffic") == "true":
        problems.append("application: usesCleartextTraffic is true")
    if attr(app, "testOnly") == "true":
        problems.append("application: testOnly is true")
    for required in ("networkSecurityConfig", "dataExtractionRules", "fullBackupContent"):
        if not attr(app, required):
            problems.append(f"application: android:{required} is missing")

    for tag in COMPONENT_TAGS:
        for el in app.iter(tag):
            name = attr(el, "name")
            if name in FORBIDDEN_COMPONENTS and el.get("{http://schemas.android.com/tools}node") != "remove":
                problems.append(f"{tag} {name}: must not be present")
            exported = attr(el, "exported")
            if exported is None and el.find("intent-filter") is not None:
                problems.append(f"{tag} {name}: has an intent filter but no explicit android:exported")
            if exported != "true":
                continue
            if name not in ALLOWED_EXPORTED:
                problems.append(f"{tag} {name}: exported but not reviewed (ALLOWED_EXPORTED)")
                continue
            needed = ALLOWED_EXPORTED[name]
            if needed is not None and attr(el, "permission") != needed:
                problems.append(f"{tag} {name}: must require permission {needed}")

    for el in root.iter("uses-permission"):
        name = attr(el, "name")
        if name not in ALLOWED_PERMISSIONS:
            problems.append(f"uses-permission {name}: not reviewed (ALLOWED_PERMISSIONS)")
    return problems


def check_network_config(root):
    problems = []
    base = root.find("base-config")
    if base is None or base.get("cleartextTrafficPermitted") != "false":
        problems.append('network config: base-config must set cleartextTrafficPermitted="false"')
    for dc in root.iter("domain-config"):
        if dc.get("cleartextTrafficPermitted") == "true":
            problems.append("network config: a domain-config permits cleartext traffic")
    for parent in [base, *root.iter("domain-config")]:
        if parent is None:
            continue
        for cert in parent.iter("certificates"):
            if cert.get("src") != "system":
                problems.append(f'network config: release trust anchors include "{cert.get("src")}"')
            if cert.get("overridePins") == "true":
                problems.append("network config: overridePins outside debug-overrides")
    return problems


def main(argv):
    if len(argv) != 3:
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        return 2
    problems = check_manifest(ET.parse(argv[1]).getroot()) + check_network_config(ET.parse(argv[2]).getroot())
    for p in problems:
        print(f"::error::{p}")
    if problems:
        print(f"Release manifest check FAILED ({len(problems)} problem(s)).")
        return 1
    print("Release manifest check passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
