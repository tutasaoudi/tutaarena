"""اختبارات المرحلة J: نماذج ومدير الحزم."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.packaging import (
    Package,
    Project,
    Dependency,
    Registry,
    PackageError,
    parse_semver,
    compare_versions,
    satisfies,
    format_semver,
)
from ampl.packagemanager import PackageManager


class TestSemver:
    def test_parse_valid(self):
        assert parse_semver("1.2.3") == (1, 2, 3)
        assert parse_semver("0.0.1") == (0, 0, 1)
        assert parse_semver("10.20.30") == (10, 20, 30)

    def test_parse_invalid(self):
        with pytest.raises(PackageError):
            parse_semver("1.2")
        with pytest.raises(PackageError):
            parse_semver("1.2.3.4")
        with pytest.raises(PackageError):
            parse_semver("")

    def test_compare(self):
        assert compare_versions("1.0.0", "1.0.0") == 0
        assert compare_versions("1.0.0", "1.0.1") == -1
        assert compare_versions("2.0.0", "1.9.9") == 1

    def test_format(self):
        assert format_semver((1, 2, 3)) == "1.2.3"

    def test_satisfies(self):
        assert satisfies("1.2.0", "==1.2.0")
        assert satisfies("1.5.0", ">=1.0.0, <2.0.0")
        assert not satisfies("2.0.0", "<2.0.0")
        assert not satisfies("1.0.0", ">1.0.0")


class TestPackage:
    def test_create_and_serialize(self):
        pkg = Package(name="mathlib", version="1.0.0",
                      description="مكتبة رياضيات")
        d = pkg.to_dict()
        pkg2 = Package.from_dict(d)
        assert pkg2.name == "mathlib"
        assert pkg2.version == "1.0.0"
        assert pkg2.description == "مكتبة رياضيات"

    def test_invalid_name(self):
        with pytest.raises(PackageError):
            Package(name="123bad", version="1.0.0")

    def test_dependencies(self):
        pkg = Package(
            name="app", version="1.0.0",
            dependencies=[Dependency("mathlib", ">=1.0.0")],
        )
        assert pkg.dependencies[0].name == "mathlib"
        assert pkg.dependencies[0].satisfies("1.5.0")
        assert not pkg.dependencies[0].satisfies("0.9.0")


class TestProject:
    def test_toml_roundtrip(self):
        p = Project(name="proj", version="2.0.0", author="أ",
                    description="وصف")
        p.dependencies.append(Dependency("mathlib", "==1.2.0"))
        text = p.to_toml()
        p2 = Project.from_toml(text)
        assert p2.name == "proj"
        assert p2.version == "2.0.0"
        assert p2.author == "أ"
        assert p2.dependencies[0].name == "mathlib"
        assert p2.dependencies[0].version == "==1.2.0"

    def test_toml_defaults(self):
        text = 'name = "x"\n'
        p = Project.from_toml(text)
        assert p.version == "0.1.0"
        assert p.main == "main.mpl"


class TestRegistry:
    def _registry(self):
        r = Registry()
        r.add(Package(name="mathlib", version="1.0.0"))
        r.add(Package(name="mathlib", version="2.0.0"))
        r.add(Package(name="textlib", version="1.0.0"))
        return r

    def test_latest(self):
        assert self._registry().get_latest("mathlib").version == "2.0.0"

    def test_find_with_constraint(self):
        r = self._registry()
        assert r.find("mathlib", ">=1.5.0").version == "2.0.0"
        assert r.find("mathlib", "<1.5.0").version == "1.0.0"
        assert r.find("mathlib", ">=3.0.0") is None
        assert r.find("nope") is None

    def test_resolve(self):
        r = self._registry()
        resolved = r.resolve([
            Dependency("mathlib", ">=1.0.0"),
            Dependency("textlib"),
        ])
        assert len(resolved) == 2
        assert resolved[0].name == "mathlib"

    def test_resolve_not_found(self):
        r = self._registry()
        with pytest.raises(PackageError):
            r.resolve([Dependency("nope")])

    def test_resolve_version_mismatch(self):
        r = self._registry()
        with pytest.raises(PackageError):
            r.resolve([Dependency("mathlib", ">=9.0.0")])

    def test_versions(self):
        r = self._registry()
        assert r.versions("mathlib") == ["2.0.0", "1.0.0"]


class TestPackageManager:
    def test_create_project(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        project = pm.create_project("myproj", str(tmp_path / "proj"),
                                    description="وصف")
        assert os.path.exists(tmp_path / "proj" / "ampl.toml")
        assert os.path.exists(tmp_path / "proj" / "main.mpl")
        assert project.name == "myproj"

    def test_publish_and_install(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        pm.create_project("mathlib", str(tmp_path / "mathlib"))
        pkg = pm.publish(str(tmp_path / "mathlib"), version="1.5.0")
        assert pkg.version == "1.5.0"

        # نشر إصدار ثانٍ
        pm.publish(str(tmp_path / "mathlib"), version="2.0.0")

        # مشروع يعتمد على mathlib
        pm.create_project("app", str(tmp_path / "app"))
        toml = tmp_path / "app" / "ampl.toml"
        toml.write_text(
            'name = "app"\nversion = "0.1.0"\n\n'
            '[dependencies]\n"mathlib" = ">=1.0.0"\n',
            encoding="utf-8",
        )
        installed = pm.install(str(tmp_path / "app"))
        assert len(installed) == 1
        assert installed[0].name == "mathlib"
        assert installed[0].version == "2.0.0"  # أحدث إصدار

        # الحزم المثبتة
        names = [p.name for p in pm.installed()]
        assert "mathlib" in names

    def test_publish_duplicate(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        pm.create_project("lib", str(tmp_path / "lib"))
        pm.publish(str(tmp_path / "lib"), version="1.0.0")
        with pytest.raises(PackageError):
            pm.publish(str(tmp_path / "lib"), version="1.0.0")

    def test_install_missing_package(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        pm.create_project("app", str(tmp_path / "app"))
        toml = tmp_path / "app" / "ampl.toml"
        toml.write_text(
            'name = "app"\nversion = "0.1.0"\n\n'
            '[dependencies]\n"ghost" = ">=1.0.0"\n',
            encoding="utf-8",
        )
        with pytest.raises(PackageError):
            pm.install(str(tmp_path / "app"))

    def test_build_project(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        proj = pm.create_project("myproj", str(tmp_path / "proj"))
        paths = pm.build(str(tmp_path / "proj"))
        assert len(paths) == 1
        assert os.path.exists(paths[0])
        assert "bytecode" in open(paths[0], encoding="utf-8").read()

    def test_update_project(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        pm.create_project("mathlib", str(tmp_path / "mathlib"))
        pm.publish(str(tmp_path / "mathlib"), version="1.0.0")
        pm.publish(str(tmp_path / "mathlib"), version="1.2.0")

        pm.create_project("app", str(tmp_path / "app"))
        toml = tmp_path / "app" / "ampl.toml"
        toml.write_text(
            'name = "app"\nversion = "0.1.0"\n\n'
            '[dependencies]\n"mathlib" = ">=1.0.0"\n',
            encoding="utf-8",
        )
        updated = pm.update(str(tmp_path / "app"))
        assert updated[0].version == "1.2.0"

    def test_test_project(self, tmp_path):
        pm = PackageManager(
            registry_dir=str(tmp_path / "reg"),
            packages_dir=str(tmp_path / "pkgs"),
        )
        proj = pm.create_project("myproj", str(tmp_path / "proj"))
        test_file = tmp_path / "proj" / "proj_test.mpl"
        test_file.write_text(
            'تعريف أ = 2 + 3\nعرض أ\n# توقع: 5\n',
            encoding="utf-8",
        )
        result = pm.test_project(str(tmp_path / "proj"))
        assert result["total"] >= 1
        assert result["passed"] == 1
