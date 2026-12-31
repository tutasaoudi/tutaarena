"""اختبارات المرحلة K: بنية Android (manifest، APK، AAB، محاكٍ)."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.android.manifest import Manifest, Activity, ManifestError
from ampl.android.apk import build_apk, inspect_apk, ApkError
from ampl.android.bundle import build_aab, inspect_bundle, BundleError
from ampl.android.emulator import (AndroidEmulator, AndroidDevice,
                                   EmulatorError)


class TestManifest:
    def test_create_and_xml(self):
        m = Manifest(package="com.example.app", app_name="تطبيق")
        m.add_activity(Activity(name="MainActivity", launcher=True))
        xml = m.to_xml()
        assert 'package="com.example.app"' in xml
        assert "MainActivity" in xml
        assert "<manifest" in xml

    def test_invalid_package(self):
        with pytest.raises(ManifestError):
            Manifest(package="invalid_name", app_name="x")

    def test_invalid_abi(self):
        with pytest.raises(ManifestError):
            Manifest(package="com.a.b", app_name="x",
                     abi_filters=["mips"])

    def test_launcher_activity(self):
        m = Manifest(package="com.example.app", app_name="x")
        m.add_activity(Activity(name="A", launcher=True))
        m.add_activity(Activity(name="B"))
        assert m.launcher_activity.name == "A"

    def test_from_dict(self):
        m = Manifest.from_dict({
            "package": "com.example.app", "app_name": "تطبيق",
            "activities": [{"name": "MainActivity", "launcher": True}],
            "permissions": ["android.permission.INTERNET"],
        })
        assert m.package == "com.example.app"
        assert "INTERNET" in m.to_xml()


class TestApk:
    def _manifest(self):
        m = Manifest(package="com.example.app", app_name="تطبيق")
        m.add_activity(Activity(name="MainActivity", launcher=True))
        return m

    def test_build_apk(self, tmp_path):
        apk = str(tmp_path / "app.apk")
        result = build_apk(self._manifest(), b'{"bytecode": []}',
                           output_path=apk)
        assert os.path.exists(apk)
        assert result.size_bytes > 0
        assert "AndroidManifest.xml" in result.entries
        assert "assets/main.bc" in result.entries

    def test_inspect_apk(self, tmp_path):
        apk = str(tmp_path / "app.apk")
        build_apk(self._manifest(), b"{}", output_path=apk)
        info = inspect_apk(apk)
        assert info["valid"]
        assert "AndroidManifest.xml" in info["entries"]

    def test_inspect_invalid(self, tmp_path):
        bad = str(tmp_path / "bad.apk")
        with open(bad, "w") as f:
            f.write("not a zip")
        info = inspect_apk(bad)
        assert not info["valid"]

    def test_invalid_asset_path(self, tmp_path):
        with pytest.raises(ApkError):
            build_apk(self._manifest(), b"{}",
                      output_path=str(tmp_path / "a.apk"),
                      extra_assets={"../bad": b"x"})


class TestBundle:
    def _manifest(self):
        m = Manifest(package="com.example.app", app_name="تطبيق")
        m.add_activity(Activity(name="MainActivity", launcher=True))
        return m

    def test_build_aab(self, tmp_path):
        aab = str(tmp_path / "app.aab")
        result = build_aab(self._manifest(), b'{"bytecode": []}',
                           output_path=aab)
        assert os.path.exists(aab)
        assert result.size_bytes > 0
        info = inspect_bundle(aab)
        assert info["valid"]


class TestEmulator:
    def test_device_activities(self):
        device = AndroidDevice(manifest_package="com.example.app")
        device.register_activity("MainActivity")
        device.start_activity("MainActivity")
        assert device.current_activity == "MainActivity"
        device.add_view("زر_الحساب")
        assert "زر_الحساب" in device.get_views()
        device.stop_activity("MainActivity")
        assert device.current_activity is None

    def test_install_and_run(self, tmp_path):
        # بناء APK ثم تشغيله على المحاكي
        from ampl.android.manifest import Manifest, Activity
        m = Manifest(package="com.example.app", app_name="تطبيق")
        m.add_activity(Activity(name="MainActivity", launcher=True))
        apk = str(tmp_path / "app.apk")
        build_apk(m, b'{"bytecode": [], "functions": {}}',
                  output_path=apk)

        emulator = AndroidEmulator()
        info = emulator.install(apk)
        assert info["package"] == "com.example.app"

        result = emulator.run(apk)
        assert "output" in result
        assert "views" in result

    def test_load_invalid_apk(self, tmp_path):
        bad = str(tmp_path / "bad.apk")
        with open(bad, "w") as f:
            f.write("not a zip")
        emulator = AndroidEmulator()
        with pytest.raises(EmulatorError):
            emulator.install(bad)


class TestAndroidStdlibExecution:
    """تطبيق AMPL حقيقي يستخدم دوال Android APIs على المحاكي."""

    def test_run_app_with_android_api(self, tmp_path):
        from ampl.android.manifest import Manifest, Activity
        from ampl.compiler import compile_program
        # برنامج AMPL يستخدم دوال Android
        # (جهاز متغير خارجي يفرضه المحاكي، ولا يُعرّف في البرنامج)
        source = (
            'دالة إنشاء_تطبيق(جهاز) = نشاط(جهاز, "MainActivity")\n'
            'تعريف النتيجة = إنشاء_تطبيق(جهاز)\n'
            'عرض النتيجة\n'
        )
        m = Manifest(package="com.example.app", app_name="تطبيق")
        m.add_activity(Activity(name="MainActivity", launcher=True))
        compiled = compile_program(source, "app.mpl", run=False)
        assert compiled.success
        apk = str(tmp_path / "app.apk")
        import json as _json
        payload = _json.dumps(
            {"bytecode": compiled.bytecode,
             "functions": compiled.functions},
            ensure_ascii=False,
            default=lambda o: getattr(o, "value", str(o)))
        build_apk(m, payload.encode("utf-8"), output_path=apk)

        emulator = AndroidEmulator()
        result = emulator.run(apk)
        assert "تم تشغيل النشاط" in str(result["output"])
