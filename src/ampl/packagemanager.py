"""
AMPL Phase J: مدير الحزم (Package Manager).

يتيح: إنشاء مشروع، تثبيت/تحديث الحزم من السجل، إعلان (نشر)
حزم، التحقق من الاعتماديات، والبناء والاختبار المحلي.
جميع التخزين في الدلائل المحلية (دليل registry الافتراضي) —
لا يعتمد على أي خدمة خارجية.
"""

from __future__ import annotations

import json
import os
import re
from typing import Dict, List, Optional

from .packaging import (
    Package,
    Project,
    Dependency,
    Registry,
    PackageError,
)


def _json_default(obj):
    """تحويل أنواع BigInt/Rational/DecimalExact إلى نصوص لـ JSON serialization."""
    try:
        from .mathcore.exact import BigInt, Rational, DecimalExact
        if isinstance(obj, (BigInt, Rational, DecimalExact)):
            return str(obj)
    except ImportError:
        pass
    return str(obj)


def default_registry_dir() -> str:
    return os.path.join(os.path.expanduser("~"), ".ampl", "registry")


def default_packages_dir() -> str:
    return os.path.join(os.path.expanduser("~"), ".ampl", "packages")


class PackageManager:
    """مدير الحزم: التفاعل مع السجل والمشاريع المحلية."""

    def __init__(
        self,
        registry_dir: Optional[str] = None,
        packages_dir: Optional[str] = None,
    ) -> None:
        self.registry_dir = registry_dir or default_registry_dir()
        self.packages_dir = packages_dir or default_packages_dir()
        os.makedirs(self.registry_dir, exist_ok=True)
        os.makedirs(self.packages_dir, exist_ok=True)

    # ---- السجل ----------------------------------------------------

    def _registry_path(self, name: str) -> str:
        return os.path.join(self.registry_dir, f"{name}.json")

    def load_registry(self, name: str) -> Registry:
        """تحميل سجل حزمة من الملف JSON."""
        path = self._registry_path(name)
        registry = Registry()
        if os.path.exists(path):
            with open(path, encoding="utf-8") as fh:
                data = json.load(fh)
            for entry in data.get("versions", []):
                registry.add_from_dict(entry)
        return registry

    def save_registry(self, name: str, registry: Registry) -> str:
        """حفظ سجل حزمة بالصيغة JSON."""
        path = self._registry_path(name)
        versions = [p.to_dict() for p in registry.versions_pkgs(name)]
        with open(path, "w", encoding="utf-8") as fh:
            json.dump({"name": name, "versions": versions}, fh,
                      ensure_ascii=False, indent=2)
        return path

    # ---- إنشاء المشروع ---------------------------------------------

    def create_project(self, name: str, path: str,
                       description: str = "") -> Project:
        """إنشاء مشروع AMPL جديد مع ampl.toml و main.mpl."""
        if not re.match(r"^[A-Za-z][A-Za-z0-9_.-]*$", name):
            raise PackageError(f"اسم المشروع غير صالح: '{name}'",
                               "bad_name")
        os.makedirs(path, exist_ok=True)
        project = Project(name=name, description=description)
        with open(os.path.join(path, "ampl.toml"), "w",
                  encoding="utf-8") as fh:
            fh.write(project.to_toml())
        with open(os.path.join(path, "main.mpl"), "w",
                  encoding="utf-8") as fh:
            fh.write(
                f'# مشروع {name}\n'
                'عرض "مرحبا من مشروع AMPL"\n'
            )
        return project

    # ---- تثبيت / تحديث -------------------------------------------

    def install(self, project_dir: str) -> List[Package]:
        """تثبيت اعتماديات المشروع المحلية في دليل الـ packages."""
        toml_path = os.path.join(project_dir, "ampl.toml")
        if not os.path.exists(toml_path):
            raise PackageError(f"لا يوجد ampl.toml في '{project_dir}'",
                               "no_manifest")
        project = Project.from_toml(
            open(toml_path, encoding="utf-8").read()
        )
        if not project.dependencies:
            return []
        registry = self._merged_registry()
        resolved = registry.resolve(project.dependencies)
        installed: List[Package] = []
        for pkg in resolved:
            self._install_package(pkg)
            installed.append(pkg)
        return installed

    def update(self, project_dir: str) -> List[Package]:
        """تحديث الاعتماديات إلى أحدث الإصدارات المتاحة."""
        toml_path = os.path.join(project_dir, "ampl.toml")
        if not os.path.exists(toml_path):
            raise PackageError("لا يوجد ampl.toml", "no_manifest")
        project = Project.from_toml(
            open(toml_path, encoding="utf-8").read()
        )
        registry = self._merged_registry()
        installed: List[Package] = []
        for dep in project.dependencies:
            pkg = registry.get_latest(dep.name)
            if pkg is None:
                raise PackageError(
                    f"الحزمة '{dep.name}' غير متوفرة", "package_not_found")
            if not dep.satisfies(pkg.version):
                raise PackageError(
                    f"أحدث إصدار للحزمة '{dep.name}' ({pkg.version}) "
                    f"لا يفي بالقيد '{dep.version}'", "version_not_found")
            self._install_package(pkg)
            installed.append(pkg)
        return installed

    def _merged_registry(self) -> Registry:
        """سجل شامل يجمع كل سجلات الحزم المتاحة محلياً."""
        registry = Registry()
        if os.path.isdir(self.registry_dir):
            for fname in sorted(os.listdir(self.registry_dir)):
                if fname.endswith(".json"):
                    name = fname[:-5]
                    for pkg in self.load_registry(name).versions_pkgs(name):
                        registry.add(pkg)
        return registry

    def _install_package(self, pkg: Package) -> str:
        """حفظ معلومات الحزمة المثبتة (دليله + وصفته)."""
        dest = os.path.join(self.packages_dir, f"{pkg.name}-{pkg.version}")
        os.makedirs(dest, exist_ok=True)
        with open(os.path.join(dest, "package.json"), "w",
                  encoding="utf-8") as fh:
            json.dump(pkg.to_dict(), fh, ensure_ascii=False, indent=2)
        return dest

    def installed(self) -> List[Package]:
        """قائمة الحزم المثبتة حالياً."""
        out: List[Package] = []
        if os.path.isdir(self.packages_dir):
            for dirname in sorted(os.listdir(self.packages_dir)):
                info_path = os.path.join(self.packages_dir, dirname,
                                         "package.json")
                if os.path.exists(info_path):
                    with open(info_path, encoding="utf-8") as fh:
                        out.append(Package.from_dict(json.load(fh)))
        return out

    # ---- النشر ----------------------------------------------------

    def publish(self, package_dir: str, version: Optional[str] = None) -> Package:
        """نشر حزمة من دليلها: حفظ سجلها ووصفتها في السجل."""
        pkg_path = os.path.join(package_dir, "ampl.toml")
        if not os.path.exists(pkg_path):
            raise PackageError("لا يوجد ampl.toml", "no_manifest")
        project = Project.from_toml(
            open(pkg_path, encoding="utf-8").read()
        )
        ver = version or project.version
        pkg = Package(
            name=project.name,
            version=ver,
            description=project.description,
            author=project.author,
            dependencies=project.dependencies,
            entry=project.main,
        )
        registry = self.load_registry(pkg.name)
        for existing in registry.versions_pkgs(pkg.name):
            if existing.version == pkg.version:
                raise PackageError(
                    f"الإصدار {pkg.version} من الحزمة '{pkg.name}' "
                    "منشور مسبقاً", "duplicate")
        registry.add(pkg)
        self.save_registry(pkg.name, registry)
        self._install_package(pkg)
        return pkg

    # ---- الإنشاء والاختبار ----------------------------------------

    def build(self, project_dir: str) -> List[str]:
        """بناء المشروع: التجميع عبر compiler.compile() + حفظ bytecode."""
        toml_path = os.path.join(project_dir, "ampl.toml")
        if os.path.exists(toml_path):
            project = Project.from_toml(
                open(toml_path, encoding="utf-8").read()
            )
            main = project.main
        else:
            main = "main.mpl"
        source_path = os.path.join(project_dir, main)
        if not os.path.exists(source_path):
            raise PackageError(f"لا يوجد الملف الرئيسي '{main}'",
                               "no_main")
        from . import compiler
        with open(source_path, encoding="utf-8") as fh:
            source = fh.read()
        result = compiler.compile_program(source, filename=source_path)
        if not result.success:
            raise PackageError("البناء فشل: أخطاء مثبتة", "build_failed")
        out_dir = os.path.join(project_dir, "build")
        os.makedirs(out_dir, exist_ok=True)
        code_path = os.path.join(out_dir, "project.bc")
        with open(code_path, "w", encoding="utf-8") as fh:
            json.dump({"bytecode": result.bytecode,
                       "functions": {k: v for k, v in
                                     result.functions.items()}},
                      fh, ensure_ascii=False, default=_json_default)
        return [code_path]

    def test_project(self, project_dir: str) -> dict:
        """اختبار المشروع: تشغيل ملفات الاختبار عبر testrunner."""
        from .testrunner import run_tests, summary
        results = run_tests(project_dir)
        passed, total = summary(results)
        return {
            "passed": passed,
            "failed": total - passed,
            "total": total,
            "results": [r.to_dict() for r in results],
        }
