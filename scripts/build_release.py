#!/usr/bin/env python3
"""بناء حزم الإصدارة (Release Assets) لـ AMPL.

يُنتج الأصول التالية:
1. Linux: executable مستقل (PyInstaller)
2. Android: APK (من نظام android build الموجود)
3. Windows: حزمة portable zip (مصدر + launcher)

الاستخدام:
    python3 scripts/build_release.py
"""

from __future__ import annotations

import os
import sys
import json
import shutil
import zipfile
import subprocess
import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "src"
RELEASES = ROOT / "releases"
RELEASES.mkdir(exist_ok=True)

VERSION = "0.1.0"


def log(msg: str):
    print(f"[{msg}]")


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def build_linux() -> Path:
    """بناء executable Linux عبر zipapp (بديل PyInstaller عندما لا يكون libpython متاحاً)."""
    log("بناء Linux executable…")
    out_dir = RELEASES / "linux"
    out_dir.mkdir(exist_ok=True)

    # محاولة PyInstaller أولاً
    try:
        exe = _build_linux_pyinstaller(out_dir)
        if exe:
            return exe
    except Exception:
        pass

    # بديل: zipapp — executable Python مستقل
    log("  PyInstaller غير متاح، استخدام zipapp…")
    app_dir = ROOT / "build" / "ampl_app"
    app_dir.mkdir(parents=True, exist_ok=True)

    # نسخ src/ampl مباشرة كـ ampl داخل app_dir
    shutil.copytree(SRC / "ampl", app_dir / "ampl", dirs_exist_ok=True)

    # إنشاء __main__.py — يضيف الـ zipapp نفسه إلى sys.path
    (app_dir / "__main__.py").write_text(
        "import sys, os\n"
        "# zipapp: أضف مسار الملف نفسه لـ sys.path ليتمكن من استيراد ampl\n"
        "zip_path = os.path.abspath(sys.argv[0])\n"
        "if zip_path not in sys.path:\n"
        "    sys.path.insert(0, zip_path)\n"
        "from ampl.cli import main\n"
        "sys.exit(main())\n",
        encoding="utf-8",
    )

    exe = out_dir / "ampl"
    import zipfile
    with zipfile.ZipFile(exe, "w", zipfile.ZIP_DEFLATED) as zf:
        for root, dirs, files in os.walk(app_dir):
            for f in files:
                fp = Path(root) / f
                arcname = os.path.relpath(fp, app_dir)
                zf.write(fp, arcname)

    shutil.rmtree(app_dir)
    os.chmod(exe, 0o755)

    # اختبار سريع
    env = dict(os.environ)
    result = subprocess.run(
        [sys.executable, str(exe), "--version"],
        capture_output=True, text=True, env=env,
    )
    if result.returncode != 0:
        log(f"  تحذير: اختبار الإصدار فشل: {result.stderr.strip()[:100]}")

    log(f"✓ Linux executable: {exe} ({exe.stat().st_size // 1024} KB)")
    return exe


def _build_linux_pyinstaller(out_dir: Path) -> Path | None:
    """محاولة بناء عبر PyInstaller. يُرجِع None إذا فشل."""
    entry = SRC / "ampl" / "cli.py"
    cmd = [
        sys.executable, "-m", "PyInstaller",
        "--onefile",
        "--name", "ampl",
        "--distpath", str(out_dir),
        "--workpath", str(out_dir / "build"),
        "--specpath", str(out_dir),
        "--hidden-import", "ampl.stdlib.builtins",
        "--collect-all", "ampl",
        str(entry),
    ]
    result = subprocess.run(cmd, capture_output=True, text=True, cwd=str(ROOT))
    if result.returncode != 0:
        return None
    exe = out_dir / "ampl"
    return exe if exe.exists() else None


def build_android() -> Path:
    """بناء APK لتطبيق AMPL."""
    log("بناء Android APK…")
    out_dir = RELEASES / "android"
    out_dir.mkdir(exist_ok=True)

    # إنشاء مشروع Android بسيط
    proj_dir = ROOT / "build" / "ampl_android_app"
    proj_dir.mkdir(parents=True, exist_ok=True)

    # كتابة ampl.toml (صيغة TOML)
    (proj_dir / "ampl.toml").write_text(
        'name = "ampl_app"\n'
        'version = "0.1.0"\n'
        'main = "main.mpl"\n',
        encoding="utf-8",
    )

    # كتابة main.mpl (تطبيق بسيط يعرض نتيجة)
    (proj_dir / "main.mpl").write_text(
        "تعريف ناتج = عاملي(5)\n"
        "دالة عاملي(ن) =\n"
        "    عند ن ≤ 1 نفذ\n"
        "        استدعاء 1\n"
        "    وإلا\n"
        "        استدعاء ن × عاملي(ن - 1)\n"
        "عرض ناتج\n",
        encoding="utf-8",
    )

    # كتابة android_manifest.json (اسم حزمة ASCII صالح لـ Android)
    (proj_dir / "android_manifest.json").write_text(
        json.dumps({
            "package": "com.ampl.app",
            "app_name": "تطبيق AMPL",
            "version": VERSION,
        }, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )

    apk_path = out_dir / f"ampl-{VERSION}.apk"
    env = dict(os.environ, PYTHONPATH=str(SRC))
    result = subprocess.run(
        [sys.executable, "-m", "ampl.cli", "android", "build",
         "--output", str(apk_path), str(proj_dir)],
        capture_output=True, text=True, cwd=str(ROOT), env=env,
    )
    if result.returncode != 0:
        print(result.stdout)
        print(result.stderr)
        raise RuntimeError("فشل بناء APK")

    log(f"✓ Android APK: {apk_path} ({apk_path.stat().st_size // 1024} KB)")
    return apk_path


def build_windows() -> Path:
    """بناء حزمة Windows portable (مصدر + launcher)."""
    log("بناء Windows portable…")
    out_dir = RELEASES / "windows"
    out_dir.mkdir(exist_ok=True)

    win_dir = out_dir / f"ampl-{VERSION}-windows"
    win_dir.mkdir(exist_ok=True)

    # نسخ src
    shutil.copytree(SRC, win_dir / "src", dirs_exist_ok=True)

    # نسخ README، CHANGELOG
    shutil.copy2(ROOT / "README.md", win_dir / "README.md")
    shutil.copy2(ROOT / "CHANGELOG.md", win_dir / "CHANGELOG.md")
    shutil.copy2(ROOT / "pyproject.toml", win_dir / "pyproject.toml")

    # نسخ أمثلة
    shutil.copytree(ROOT / "examples", win_dir / "examples", dirs_exist_ok=True)

    # إنشاء launcher batch
    (win_dir / "ampl.bat").write_text(
        '@echo off\n'
        'setlocal\n'
        'set PYTHONPATH=%~dp0src\n'
        'python -m ampl.cli %*\n'
        'endlocal\n',
        encoding="utf-8",
    )

    # إنشاء install/run script
    (win_dir / "install.bat").write_text(
        '@echo off\n'
        'echo تثبيت AMPL v' + VERSION + '\n'
        'echo.\n'
        'echo المتطلبات: Python 3.10+ مثبت على النظام\n'
        'echo.\n'
        'echo لتثبيت AMPL كحزمة:\n'
        'echo     pip install --break-system-packages .\n'
        'echo.\n'
        'echo لتشغيل AMPL مباشرة:\n'
        'echo     ampl.bat run program.mpl\n'
        'echo.\n'
        'pause\n',
        encoding="utf-8",
    )

    # ضغط الحزمة
    zip_path = out_dir / f"ampl-{VERSION}-windows.zip"
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        for root, dirs, files in os.walk(win_dir):
            for f in files:
                fp = Path(root) / f
                arcname = os.path.relpath(fp, out_dir)
                zf.write(fp, arcname)

    shutil.rmtree(win_dir)
    log(f"✓ Windows portable: {zip_path} ({zip_path.stat().st_size // 1024} KB)")
    return zip_path


def build_source_tarball() -> Path:
    """بناء حزمة المصدر (source tarball) لجميع المنصات."""
    log("بناء source tarball…")
    out_dir = RELEASES / "source"
    out_dir.mkdir(exist_ok=True)

    src_dir = out_dir / f"ampl-{VERSION}"
    src_dir.mkdir(exist_ok=True)

    # نسخ كل الملفات المصدرية
    for item in ROOT.iterdir():
        if item.name in (".git", ".gitignore", "releases", "build",
                         ".pytest_cache", "__pycache__", "bench",
                         "الملف_المصدر.mpl"):
            continue
        if item.is_dir():
            shutil.copytree(item, src_dir / item.name, dirs_exist_ok=True)
        else:
            shutil.copy2(item, src_dir / item.name)

    # ضغط
    tar_path = out_dir / f"ampl-{VERSION}.tar.gz"
    import tarfile
    with tarfile.open(tar_path, "w:gz") as tf:
        tf.add(src_dir, arcname=src_dir.name)

    shutil.rmtree(src_dir)
    log(f"✓ Source tarball: {tar_path} ({tar_path.stat().st_size // 1024} KB)")
    return tar_path


def main():
    log(f"بدء بناء الإصدارة v{VERSION}")
    log(f"المسار الجذر: {ROOT}")
    log("")

    artifacts = []

    try:
        artifacts.append(("linux", build_linux()))
    except Exception as e:
        log(f"✗ Linux بناء فشل: {e}")

    try:
        artifacts.append(("android", build_android()))
    except Exception as e:
        log(f"✗ Android بناء فشل: {e}")

    try:
        artifacts.append(("windows", build_windows()))
    except Exception as e:
        log(f"✗ Windows بناء فشل: {e}")

    try:
        artifacts.append(("source", build_source_tarball()))
    except Exception as e:
        log(f"✗ Source بناء فشل: {e}")

    log("")
    log("=" * 50)
    log(f"الأصول المنتجة (v{VERSION}):")
    log("=" * 50)
    for name, path in artifacts:
        size = path.stat().st_size
        if size > 1024 * 1024:
            size_str = f"{size / 1024 / 1024:.1f} MB"
        else:
            size_str = f"{size // 1024} KB"
        log(f"  [{name}] {path.name}  ({size_str})")
        log(f"          SHA-256: {sha256(path)[:16]}…")

    log("")
    log("✓ اكتمل بناء الإصدارة.")


if __name__ == "__main__":
    main()
