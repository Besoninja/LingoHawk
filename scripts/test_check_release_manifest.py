"""Tests for check-release-manifest.py with fabricated manifests. Run: python3 -m unittest discover -s scripts"""
import importlib.util
import pathlib
import unittest
import xml.etree.ElementTree as ET

_spec = importlib.util.spec_from_file_location(
    "check_release_manifest", pathlib.Path(__file__).with_name("check-release-manifest.py")
)
crm = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(crm)

NS = 'xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools"'
APP_OK = (
    'android:allowBackup="false" android:networkSecurityConfig="@xml/n" '
    'android:dataExtractionRules="@xml/d" android:fullBackupContent="@xml/b"'
)
MAIN = (
    '<activity android:name="app.unilingo.translator.MainActivity" android:exported="true">'
    '<intent-filter><action android:name="android.intent.action.MAIN"/></intent-filter></activity>'
)


def manifest(app_attrs=APP_OK, components=MAIN, perms=""):
    return ET.fromstring(f"<manifest {NS}>{perms}<application {app_attrs}>{components}</application></manifest>")


NET_OK = '<network-security-config><base-config cleartextTrafficPermitted="false"><trust-anchors><certificates src="system"/></trust-anchors></base-config><debug-overrides><trust-anchors><certificates src="user"/></trust-anchors></debug-overrides></network-security-config>'


class ManifestTest(unittest.TestCase):
    def test_reviewed_manifest_passes(self):
        perms = '<uses-permission android:name="android.permission.INTERNET"/>'
        receiver = (
            '<receiver android:name="androidx.work.impl.diagnostics.DiagnosticsReceiver" android:exported="true" '
            'android:permission="android.permission.DUMP"/>'
        )
        self.assertEqual([], crm.check_manifest(manifest(components=MAIN + receiver, perms=perms)))

    def test_backup_enabled_fails(self):
        attrs = APP_OK.replace('allowBackup="false"', 'allowBackup="true"')
        self.assertTrue(any("allowBackup" in p for p in crm.check_manifest(manifest(app_attrs=attrs))))

    def test_backup_attribute_missing_fails(self):
        attrs = APP_OK.replace('android:allowBackup="false" ', "")
        self.assertTrue(any("allowBackup" in p for p in crm.check_manifest(manifest(app_attrs=attrs))))

    def test_debuggable_and_cleartext_fail(self):
        attrs = APP_OK + ' android:debuggable="true" android:usesCleartextTraffic="true"'
        problems = crm.check_manifest(manifest(app_attrs=attrs))
        self.assertTrue(any("debuggable" in p for p in problems))
        self.assertTrue(any("usesCleartextTraffic" in p for p in problems))

    def test_unreviewed_exported_component_fails(self):
        extra = '<service android:name="com.example.invalid.Leaky" android:exported="true"/>'
        self.assertTrue(any("not reviewed" in p for p in crm.check_manifest(manifest(components=MAIN + extra))))

    def test_allowed_component_without_its_permission_fails(self):
        receiver = '<receiver android:name="androidx.work.impl.diagnostics.DiagnosticsReceiver" android:exported="true"/>'
        self.assertTrue(any("must require permission" in p for p in crm.check_manifest(manifest(components=MAIN + receiver))))

    def test_intent_filter_without_explicit_export_fails(self):
        comp = '<activity android:name="app.unilingo.translator.MainActivity"><intent-filter/></activity>'
        self.assertTrue(any("no explicit" in p for p in crm.check_manifest(manifest(components=comp))))

    def test_unreviewed_permission_fails(self):
        perms = '<uses-permission android:name="android.permission.READ_CONTACTS"/>'
        self.assertTrue(any("READ_CONTACTS" in p for p in crm.check_manifest(manifest(perms=perms))))

    def test_firebase_auto_init_provider_fails(self):
        extra = '<provider android:name="com.google.firebase.provider.FirebaseInitProvider" android:exported="false"/>'
        self.assertTrue(any("must not be present" in p for p in crm.check_manifest(manifest(components=MAIN + extra))))


class NetworkConfigTest(unittest.TestCase):
    def test_reviewed_config_passes(self):
        self.assertEqual([], crm.check_network_config(ET.fromstring(NET_OK)))

    def test_cleartext_base_fails(self):
        cfg = NET_OK.replace('cleartextTrafficPermitted="false"', 'cleartextTrafficPermitted="true"')
        self.assertTrue(crm.check_network_config(ET.fromstring(cfg)))

    def test_user_ca_outside_debug_overrides_fails(self):
        cfg = NET_OK.replace('<certificates src="system"/>', '<certificates src="system"/><certificates src="user"/>', 1)
        self.assertTrue(any('"user"' in p for p in crm.check_network_config(ET.fromstring(cfg))))

    def test_cleartext_domain_fails(self):
        cfg = NET_OK.replace(
            "<debug-overrides>",
            '<domain-config cleartextTrafficPermitted="true"><domain>example.invalid</domain></domain-config><debug-overrides>',
        )
        self.assertTrue(any("domain-config" in p for p in crm.check_network_config(ET.fromstring(cfg))))


if __name__ == "__main__":
    unittest.main()
