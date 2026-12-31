"""
AMPL Phase K: طبقة Android — بناء APK/AAB والمحاكاة.

يتكون من:
- manifest.py: ملف تعريف التطبيق (AndroidManifest.xml)
- apk.py: باني ملفات APK
- bundle.py: باني ملفات AAB
- emulator.py: محاكي Android لتنفيذ تطبيقات AMPL محلياً
"""

from .manifest import Manifest, Activity, ManifestError
from .apk import build_apk, inspect_apk, ApkBuildResult, ApkError
from .bundle import build_aab, inspect_bundle, BundleBuildResult, BundleError
from .emulator import AndroidEmulator, AndroidDevice, EmulatorError

__all__ = [
    "Manifest", "Activity", "ManifestError",
    "build_apk", "inspect_apk", "ApkBuildResult", "ApkError",
    "build_aab", "inspect_bundle", "BundleBuildResult", "BundleError",
    "AndroidEmulator", "AndroidDevice", "EmulatorError",
]
