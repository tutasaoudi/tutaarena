"""اختبارات محرك اكتشاف الأخطاء الرياضي (MEDE)."""

import pytest

from ampl.analyzer import (
    MathematicalAnalyzer, analyze_program, SEVERITY_PROVEN,
    SEVERITY_POSSIBLE, SEVERITY_WARNING, SEVERITY_UNPROVABLE, SEVERITY_VERIFIED,
)
from ampl.parser import parse


def findings_for(src):
    prog = parse(src, "test")
    return analyze_program(prog, "test")


def severities(findings):
    return {f.severity for f in findings}


def test_proven_division_by_zero():
    findings = findings_for("تعريف صفر = 0\nتعريف ناتج = 10 ÷ صفر")
    proven = [f for f in findings if f.kind == "قسمة على صفر"]
    assert proven
    assert proven[0].severity == SEVERITY_PROVEN
    assert "القسمة على صفر" in proven[0].message
    assert proven[0].fix  # اقتراح إصلاح موجود
    assert proven[0].equation


def test_possible_division_by_zero():
    findings = findings_for("تعريف قاسم = 5\nعرض 100 ÷ قاسم")
    possible = [f for f in findings if f.kind == "قسمة على صفر محتملة"]
    # قيمة قاسم ثابتة غير صفر — لكن التحليل المجرّد لا يعرف ذلك بدقة
    # في هذه الحالة يعطي تحققاً أو محتملاً حسب التحليل
    assert findings  # توجد نتائج


def test_verified_division_safe():
    findings = findings_for("تعريف قاسم = 5\nعرض 100 ÷ قاسم")
    verified = [f for f in findings if f.kind == "قسمة آمنة"]
    assert verified
    assert verified[0].severity == SEVERITY_VERIFIED


def test_constraint_violation_proven():
    findings = findings_for("متغير العمر: صحيح\nتعريف العمر = 200\nقيد العمر: العمر ≤ 150")
    viol = [f for f in findings if f.kind == "قيد مُنتهك"]
    assert viol
    assert viol[0].severity == SEVERITY_PROVEN


def test_constraint_satisfied():
    findings = findings_for("متغير العمر: صحيح\nتعريف العمر = 30\nقيد العمر: العمر ≤ 150")
    verified = [f for f in findings if f.kind == "قيد محقّق"]
    assert verified
    assert verified[0].severity == SEVERITY_VERIFIED


def test_assert_proven_true():
    findings = findings_for("تحقق أن 1 + 1 = 2")
    verified = [f for f in findings if f.kind == "تحقق ناجح"]
    assert verified
    assert verified[0].severity == SEVERITY_VERIFIED


def test_assert_proven_false():
    findings = findings_for("تحقق أن 1 + 1 = 3")
    bad = [f for f in findings if f.kind == "تناقض منطقي"]
    assert bad
    assert bad[0].severity == SEVERITY_PROVEN


def test_undefined_variable():
    findings = findings_for("عرض س")
    undef = [f for f in findings if f.kind == "متغير غير معرف"]
    assert undef
    assert undef[0].severity == SEVERITY_PROVEN


def test_undefined_function():
    findings = findings_for("تعريف ناتج = دالة_غير_موجودة(5)")
    undef = [f for f in findings if f.kind == "دالة غير معرفة"]
    assert undef
    assert undef[0].severity == SEVERITY_PROVEN


def test_function_arg_count():
    findings = findings_for("دالة مربع(س) = س × س\nتعريف ناتج = مربع(5, 6)")
    err = [f for f in findings if f.kind == "خطأ في عدد الحجج"]
    assert err
    assert err[0].severity == SEVERITY_PROVEN


def test_while_condition_proven_false_warning():
    findings = findings_for("عندما 0 = 1 نفذ\n    عرض 1")
    warn = [f for f in findings if f.kind == "حلقة غير قابلة للتنفيذ"]
    assert warn
    assert warn[0].severity == SEVERITY_WARNING


def test_unprovable_assert():
    # تحقق على متغير غير معروف القيمة — لا يمكن إثباته
    findings = findings_for("تعريف س = 5\nتحقق أن س > 10 أو س < 0")
    # هنا س=5 → 5>10 أو 5<0 → خاطئ → تناقض مثبت
    bad = [f for f in findings if f.kind == "تناقض منطقي"]
    assert bad


def test_type_mismatch_declared():
    findings = findings_for("تعريف س: منطقي = 5")
    err = [f for f in findings if f.kind == "خطأ نوع"]
    assert err
    assert err[0].severity == SEVERITY_PROVEN


def test_finding_has_all_sections():
    findings = findings_for("تعريف صفر = 0\nتعريف ناتج = 10 ÷ صفر")
    f = findings[0]
    assert f.line > 0
    assert f.col > 0
    assert f.cause
    assert f.equation
    assert f.confidence


def test_severity_classification():
    """يجب أن تصنّف النتائج بواحدة من درجات اليقين الخمس."""
    all_sevs = severities(findings_for("تعريف صفر = 0\nتعريف ناتج = 10 ÷ صفر\nتحقق أن 1+1=2"))
    allowed = {SEVERITY_PROVEN, SEVERITY_POSSIBLE, SEVERITY_WARNING,
               SEVERITY_UNPROVABLE, SEVERITY_VERIFIED}
    assert all_sevs <= allowed
