"""
AMPL Phase J: نماذج مدير الحزم.

تمثل هذه النماذج بيانات الحزم والمشاريع كما تُحفظ في ampl.toml
وملفات registry — دون اعتماد على أي مكتبة خارجية (التحقق من
الصحة، التناسق، المقارنات كلها مبنية داخل اللغة المضيفة).
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field, asdict
from typing import Dict, List, Optional


class PackageError(Exception):
    """استثناء عام في مدير الحزم."""

    def __init__(self, message: str, code: str = "pkg_error",
                 line: int = 0, col: int = 0) -> None:
        super().__init__(message)
        self.message = message
        self.code = code
        self.line = line
        self.col = col


_SEMVER_RE = re.compile(
    r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$"
)


def parse_semver(version: str) -> tuple[int, int, int]:
    """تحلل نسخة مستوفاة الشروط رسميا (major.minor.patch) إلى أعداد."""
    version = (version or "").strip()
    if not _SEMVER_RE.match(version):
        raise PackageError(
            f"الصيغة غير صحيحة للإصدار '{version}': يلزم major.minor.patch",
            "bad_version",
        )
    m, mi, p = version.split(".")
    return int(m), int(mi), int(p)


def format_semver(parts: tuple[int, int, int]) -> str:
    return ".".join(str(x) for x in parts)


def compare_versions(a: str, b: str) -> int:
    """مقارنة إصدارين: -1 إذا a < b، 0 إذا a == b، 1 إذا a > b."""
    va, vb = parse_semver(a), parse_semver(b)
    return (va > vb) - (va < vb)


def satisfies(version: str, constraint: str) -> bool:
    """تحقق مما إذا كان الإصدار يفي بقيد (مثل >=1.2.0 أو ==2.0.0)."""
    constraint = (constraint or "").strip()
    if not constraint:
        return True
    for part in constraint.split(","):
        part = part.strip()
        op = ""
        for o in ("==", ">=", "<=", "!=", ">", "<"):
            if part.startswith(o):
                op = o
                part = part[len(o):].strip()
                break
        if not op or not _SEMVER_RE.match(part):
            raise PackageError(f"قيد غير صالح: '{constraint}'", "bad_constraint")
        rel = compare_versions(version, part)
        if op == "==" and rel != 0:
            return False
        if op == "!=" and rel == 0:
            return False
        if op == ">=" and rel < 0:
            return False
        if op == "<=" and rel > 0:
            return False
        if op == ">" and rel <= 0:
            return False
        if op == "<" and rel >= 0:
            return False
    return True


@dataclass
class Dependency:
    """اعتمادية على حزمة: اسم + قيد إصدار."""
    name: str
    version: str = ""

    @classmethod
    def from_dict(cls, d: dict) -> "Dependency":
        name = d.get("name")
        if not name:
            raise PackageError("الاعتمادية تحتاج إلى 'name'", "bad_dependency")
        return cls(name=name, version=d.get("version", ""))

    def to_dict(self) -> dict:
        return {"name": self.name, "version": self.version}

    def satisfies(self, version: str) -> bool:
        if not self.version:
            return True
        return satisfies(version, self.version)


@dataclass
class Package:
    """حزمة AMPL مسجّلة في السجل."""
    name: str
    version: str
    description: str = ""
    author: str = ""
    dependencies: List[Dependency] = field(default_factory=list)
    entry: str = "src/index.mpl"
    license: str = "MIT"

    def __post_init__(self) -> None:
        parse_semver(self.version)
        if not re.match(r"^[A-Za-z][A-Za-z0-9_.-]*$", self.name or ""):
            raise PackageError(
                f"اسم الحزمة غير صالح: '{self.name}'", "bad_name",
            )

    @classmethod
    def from_dict(cls, d: dict) -> "Package":
        name = d.get("name")
        version = d.get("version", "")
        if not name or not version:
            raise PackageError("الحزمة تحتاج إلى name و version", "bad_package")
        deps = [Dependency.from_dict(x) for x in d.get("dependencies", [])]
        return cls(
            name=name, version=version,
            description=d.get("description", ""),
            author=d.get("author", ""),
            dependencies=deps,
            entry=d.get("entry", "src/index.mpl"),
            license=d.get("license", "MIT"),
        )

    def to_dict(self) -> dict:
        return {
            "name": self.name,
            "version": self.version,
            "description": self.description,
            "author": self.author,
            "dependencies": [d.to_dict() for d in self.dependencies],
            "entry": self.entry,
            "license": self.license,
        }


@dataclass
class Project:
    """مشروع AMPL: يحفظ في ampl.toml."""
    name: str
    version: str = "0.1.0"
    author: str = ""
    dependencies: List[Dependency] = field(default_factory=list)
    main: str = "main.mpl"
    description: str = ""

    def to_toml(self) -> str:
        """تمثيل مشروع كصيغة TOML (AMPL: نحوي مبسّط)."""
        lines = [
            f'name = "{self.name}"',
            f'version = "{self.version}"',
            f'author = "{self.author}"',
            f'main = "{self.main}"',
            f'description = "{self.description}"',
            "",
        ]
        if self.dependencies:
            lines.append("[dependencies]")
            for dep in self.dependencies:
                if dep.version:
                    lines.append(f'"{dep.name}" = "{dep.version}"')
                else:
                    lines.append(f'"{dep.name}" = "*"')
        return "\n".join(lines) + "\n"

    @classmethod
    def from_toml(cls, text: str) -> "Project":
        """تحلل صيغة TOML المبسّطة لـ ampl.toml."""
        fields: Dict[str, str] = {}
        deps: List[Dependency] = []
        section = ""
        for lineno, raw in enumerate(text.splitlines(), 1):
            line = raw.split("#", 1)[0].strip()
            if not line:
                continue
            if line.startswith("[") and line.endswith("]"):
                section = line.strip("[]")
                continue
            if "=" not in line:
                raise PackageError(f"السطر {lineno}: توقع '='", "bad_toml", lineno)
            key, _, value = line.partition("=")
            key = key.strip().strip('"')
            value = value.strip().strip('"')
            if section == "dependencies":
                deps.append(Dependency(name=key, version=value.lstrip("*")))
            else:
                fields[key] = value
        name = fields.get("name")
        if not name:
            raise PackageError("ampl.toml يحتاج إلى field 'name'", "bad_toml")
        return cls(
            name=name,
            version=fields.get("version", "0.1.0"),
            author=fields.get("author", ""),
            dependencies=deps,
            main=fields.get("main", "main.mpl"),
            description=fields.get("description", ""),
        )


class Registry:
    """السجل الرسمي للحزم: إضافة، بحث، تثبيت، إعلانات الإصدارات."""

    def __init__(self) -> None:
        self._packages: Dict[str, List[Package]] = {}

    def add(self, package: Package) -> None:
        self._packages.setdefault(package.name, []).append(package)
        self._packages[package.name].sort(
            key=lambda p: parse_semver(p.version),
            reverse=True,
        )

    def add_from_dict(self, d: dict) -> Package:
        pkg = Package.from_dict(d)
        self.add(pkg)
        return pkg

    def get_latest(self, name: str) -> Optional[Package]:
        versions = self._packages.get(name)
        if not versions:
            return None
        return versions[0]

    def find(self, name: str, version_constraint: str = "") -> Optional[Package]:
        versions = self._packages.get(name, [])
        for pkg in versions:  # مرتبة تنازلياً
            if satisfies(pkg.version, version_constraint):
                return pkg
        return None

    def resolve(self, deps: List[Dependency]) -> List[Package]:
        """تحلل اعتماديات إلى حزم فعلية مع التحقق من الإتاح."""
        resolved: List[Package] = []
        for dep in deps:
            pkg = self.find(dep.name, dep.version)
            if pkg is None:
                raise PackageError(
                    f"الحزمة '{dep.name}' غير متوفرة"
                    + (f" ({dep.version})" if dep.version else ""),
                    "package_not_found",
                )
            if not dep.satisfies(pkg.version):
                raise PackageError(
                    f"لا يوجد إصدار للحزمة '{dep.name}' "
                    f"يفي بقيد '{dep.version}'",
                    "version_not_found",
                )
            resolved.append(pkg)
        return resolved

    def versions(self, name: str) -> List[str]:
        return [p.version for p in self._packages.get(name, [])]

    def versions_pkgs(self, name: str) -> List[Package]:
        """قائمة حزم (كوائف) باسم معين، مرتبة تنازلياً بالإصدار."""
        return list(self._packages.get(name, []))
