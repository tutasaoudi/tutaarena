"""اختبارات المرحلة J: أدوات التطوير (Formatter، Linter، Profiler،
مولد الوثائق، LSP)."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.devtools import (
    FormatError,
    format_source,
    format_file,
    lint_source,
    lint_file,
    LintMessage,
    LintResult,
    Profiler,
    generate_docs,
    generate_docs_file,
    LanguageServer,
)


class TestFormatter:
    def test_simple_format(self):
        out = format_source('تعريف أ = 5\nعرض أ + 2\n')
        assert "تعريف أ = 5" in out
        assert "عرض (أ + 2)" in out

    def test_function_format(self):
        src = 'دالة مربع(س) = س × س\nتعريف ب = مربع(4)\n'
        out = format_source(src)
        assert "دالة مربع(س) = (س × س)" in out
        assert "تعريف ب = مربع(4)" in out

    def test_control_format(self):
        src = (
            'عند (1 > 0) نفذ\n'
            '  عرض 2\n'
            '  وإلا\n'
            '    عرض 3\n'
            'عندما (1 < 2)\n'
            '  عرض 1\n'
            'لكل س من 1 حتى 3\n'
            '  عرض س\n'
        )
        out = format_source(src)
        assert "عند (1 > 0) نفذ" in out
        assert "  عرض 2" in out
        assert "وإلا" in out
        assert "  عرض 3" in out
        assert "عندما (1 < 2)" in out
        assert "  عرض 1" in out
        assert "لكل س من 1 حتى 3" in out
        assert "  عرض س" in out

    def test_format_invalid_source(self):
        with pytest.raises(FormatError):
            format_source('دالة = 5\n')  # خطأ نحوي

    def test_format_file(self, tmp_path):
        f = tmp_path / "a.mpl"
        f.write_text('تعريف أ = 1 + 2\n', encoding="utf-8")
        out = format_file(str(f))
        assert "تعريف أ = (1 + 2)" in out
        assert "تعريف أ = (1 + 2)" in f.read_text(encoding="utf-8")


class TestLinter:
    def test_clean_source(self):
        result = lint_source('تعريف أ = 5\nعرض أ\n')
        assert not result.errors

    def test_undefined_variable(self):
        result = lint_source('عرض غير_معروف\n')
        assert result.errors
        assert result.errors[0].severity == "خطأ مثبت"

    def test_parse_error_reported(self):
        result = lint_source('دالة 3 = 5\n')
        assert result.errors
        assert "نحوي" in result.errors[0].message

    def test_lint_file(self, tmp_path):
        f = tmp_path / "bad.mpl"
        f.write_text('عرض متغير_مفقود\n', encoding="utf-8")
        result = lint_file(str(f))
        assert result.errors


class TestProfiler:
    def test_profile_runs(self):
        prof = Profiler().profile_source('تعريف أ = 2 + 3\nعرض أ\n')
        data = prof.to_dict()
        assert data["total_time"] > 0
        assert len(data["entries"]) == 1
        assert data["entries"][0]["calls"] == 1

    def test_profile_complex(self):
        src = (
            'دالة د(س) = س × 2\n'
            'تعريف أ = د(10)\n'
            'تعريف ب = د(أ + 1)\n'
            'عرض ب\n'
        )
        prof = Profiler().profile_source(src)
        assert prof.to_dict()["total_time"] > 0


class TestDocGenerator:
    def test_docs_functions(self):
        src = (
            '# وثيقة: وثائق العرض\n'
            'دالة مجموع(أ, ب) = أ + ب\n'
            'تعريف أ = مجموع(1, 2)\n'
        )
        docs = generate_docs(src, title="وثائق الاختبار")
        assert "# وثائق الاختبار" in docs
        assert "## الدوال" in docs
        assert "### `مجموع(أ، ب)`" in docs
        assert "## المتغيرات" in docs
        assert "- `أ`" in docs

    def test_docs_no_functions(self):
        src = 'تعريف أ = 5\n'
        docs = generate_docs(src)
        assert "## الدوال" not in docs

    def test_docs_file(self, tmp_path):
        f = tmp_path / "a.mpl"
        f.write_text(
            '# وثيقة: وصف\nدالة د(س) = س\n', encoding="utf-8")
        out = generate_docs_file(str(f))
        assert os.path.exists(out)
        assert "# وثائق AMPL" in open(out, encoding="utf-8").read()


class TestLanguageServer:
    def test_diagnostics(self):
        ls = LanguageServer()
        ls.did_open("file://a.mpl", 'عرض مفقود\n')
        diags = ls.diagnostics("file://a.mpl")
        assert len(diags) == 1
        assert diags[0]["severity"] == "خطأ مثبت"

    def test_hover_variable(self):
        ls = LanguageServer()
        ls.did_open("file://a.mpl", 'تعريف أ = 5\n')
        hover = ls.hover("file://a.mpl", line=1, col=1)
        assert hover is not None
        assert "متغير" in hover["contents"]

    def test_hover_function(self):
        ls = LanguageServer()
        ls.did_open("file://a.mpl", 'دالة د(س) = س\n')
        hover = ls.hover("file://a.mpl", line=1, col=1)
        assert hover is not None
        assert "دالة" in hover["contents"]

    def test_hover_none(self):
        ls = LanguageServer()
        ls.did_open("file://a.mpl", 'تعريف أ = 5\n')
        assert ls.hover("file://a.mpl", line=99, col=1) is None

    def test_handle_jsonrpc(self):
        ls = LanguageServer()
        req = {
            "method": "textDocument/didOpen",
            "params": {"uri": "file://b.mpl",
                       "text": 'عرض مفقود\n'},
        }
        assert ls.handle(req)["result"] is None
        diags = ls.handle({
            "method": "textDocument/diagnostic",
            "params": {"uri": "file://b.mpl"},
        })["result"]
        assert len(diags) == 1

    def test_unknown_method(self):
        ls = LanguageServer()
        resp = ls.handle({"method": "bogus/method"})
        assert "error" in resp
