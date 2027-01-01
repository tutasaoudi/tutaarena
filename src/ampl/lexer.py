"""AMPL Compiler — المحلّل اللفظي (Lexer).

يحوّل النص العربي المصدر إلى رموز (tokens) مع معالجة:
- الأسماء العربية واللاتينية.
- الأرقام العربية (٠١٢...) والغربية (012...)، بما في ذلك ثنائي/ثماني/عشري/سداسي عشري.
- الرموز الرياضية القياسية.
- الكلمات المفتاحية العربية.
- التعليقات العربية (# و /* */).
"""

from __future__ import annotations

from dataclasses import dataclass

# الكلمات المفتاحية العربية — المعاني مبينة في مواصفات النحو
KEYWORDS = {
    "تعريف", "ثابت", "متغير", "دالة", "صنف",
    "عند", "عندما", "لكل", "من", "حتى", "وإلا", "نفذ",
    "تحقق", "أن", "قيد",
    "استدعاء", "عرض",
    "مصفوفة", "متجه",
    "صحيح", "كسري", "عشري", "مركب", "منطقي", "نص",
    "أى", "لا", "و", "أو",
    "أكبر", "أصغر", "يساوي", "لا_يساوي",
}

# الرموز الرياضية وتعيينها الداخلي
SYMBOLS = {
    "+": "PLUS", "-": "MINUS",
    "×": "MUL", "*": "MUL", "÷": "DIV", "/": "DIV",
    "=": "EQ", "≠": "NEQ", "<": "LT", ">": "GT",
    "≤": "LE", "≥": "GE",
    "^": "POW",
    "√": "SQRT",
    "∑": "SUM", "∏": "PROD",
    "(": "LPAREN", ")": "RPAREN",
    "[": "LBRACKET", "]": "RBRACKET",
    "{": "LBRACE", "}": "RBRACE",
    ",": "COMMA", "،": "COMMA", ";": "SEMICOLON", ":": "COLON",
    ".": "DOT",
    "∈": "IN", "∉": "NOT_IN",
    "π": "PI",
    "∞": "INFINITY",
    "!": "FACTORIAL",
    "%": "MOD",
}

# الأرقام العربية
ARABIC_DIGITS = "٠١٢٣٤٥٦٧٨٩"
ARABIC_DIGIT_MAP = {c: str(i) for i, c in enumerate(ARABIC_DIGITS)}

# الحروف العربية (عربي + تشكيل + لاتيني)
import unicodedata

_ARABIC_START = lambda ch: unicodedata.category(ch)[0] == "L" and ('؀' <= ch <= 'ۿ' or ch in 'ـ')
_LATIN_IDENT = lambda ch: ch.isascii() and (ch.isalpha() or ch == "_")


class LexError(Exception):
    """خطأ في المحلّل اللفظي."""

    def __init__(self, message: str, line: int, col: int):
        super().__init__(f"خطأ نحوي عند السطر {line}، العمود {col}: {message}")
        self.message = message
        self.line = line
        self.col = col


@dataclass(frozen=True)
class Token:
    kind: str
    value: str
    line: int
    col: int

    def __repr__(self):
        return f"Token({self.kind}, {self.value!r}, {self.line}:{self.col})"


class Lexer:
    def __init__(self, source: str, filename: str = "<ملف>"):
        self.source = source
        self.filename = filename
        self.pos = 0
        self.line = 1
        self.col = 1

    def tokenize(self) -> list[Token]:
        tokens: list[Token] = []
        while self.pos < len(self.source):
            ch = self.source[self.pos]
            if ch in " \t\r":
                self._advance()
                continue
            if ch == "\n":
                self._advance()
                tokens.append(Token("NEWLINE", "\n", self.line, self.col))
                continue
            # التعليقات
            if ch == "#":
                self._skip_line_comment()
                continue
            if ch == "/" and self.pos + 1 < len(self.source) and self.source[self.pos + 1] == "*":
                self._skip_block_comment()
                continue
            # الأرقام
            if ch.isdigit() or (ch in ARABIC_DIGIT_MAP):
                tokens.append(self._read_number())
                continue
            # الحروف العربية والأسماء
            if _ARABIC_START(ch) or _LATIN_IDENT(ch):
                tokens.append(self._read_identifier())
                continue
            # الرموز — نصدر جميعها كنوع SYMBOL مع القيمة الأصلية للرمز
            if ch in SYMBOLS:
                start_line, start_col = self.line, self.col
                self._advance()
                # توحيد الفاصلة العربية إلى الفاصلة العادية
                value = "," if ch == "،" else ch
                tokens.append(Token("SYMBOL", value, start_line, start_col))
                continue
            if ch == "'":
                tokens.append(self._read_string("'"))
                continue
            if ch == '"':
                tokens.append(self._read_string('"'))
                continue
            raise LexError(f"رمز غير متوقع: {ch!r}", self.line, self.col)
        tokens.append(Token("EOF", "", self.line, self.col))
        return tokens

    # -- helpers ---------------------------------------------------------------
    def _advance(self):
        if self.source[self.pos] == "\n":
            self.line += 1
            self.col = 1
        else:
            self.col += 1
        self.pos += 1

    def _peek(self, offset: int = 0) -> str:
        i = self.pos + offset
        return self.source[i] if i < len(self.source) else ""

    def _skip_line_comment(self):
        while self.pos < len(self.source) and self.source[self.pos] != "\n":
            self._advance()

    def _skip_block_comment(self):
        start_line, start_col = self.line, self.col
        self._advance()  # /
        self._advance()  # *
        while self.pos < len(self.source):
            if self.source[self.pos] == "*" and self._peek(1) == "/":
                self._advance()
                self._advance()
                return
            self._advance()
        raise LexError("تعليق غير مغلق", start_line, start_col)

    def _read_number(self) -> Token:
        start_line, start_col = self.line, self.col
        digits = []
        base = 10
        # الأساس (إذا كان سداسي عشري أو ثنائي أو ثماني)
        if self.source[self.pos] == "0" and self._peek(1) in ("x", "X"):
            self._advance()
            self._advance()
            base = 16
            hex_digits = "0123456789abcdefABCDEF"
            while self.pos < len(self.source) and self.source[self.pos] in hex_digits:
                digits.append(self.source[self.pos])
                self._advance()
        elif self.source[self.pos] == "0" and self._peek(1) in ("b", "B"):
            self._advance()
            self._advance()
            base = 2
            while self.pos < len(self.source) and self.source[self.pos] in "01":
                digits.append(self.source[self.pos])
                self._advance()
        elif self.source[self.pos] == "0" and self._peek(1) in ("o", "O"):
            self._advance()
            self._advance()
            base = 8
            while self.pos < len(self.source) and self.source[self.pos] in "01234567":
                digits.append(self.source[self.pos])
                self._advance()
        else:
            while self.pos < len(self.source):
                ch = self.source[self.pos]
                if ch.isdigit() and ch.isascii():
                    digits.append(ch)
                    self._advance()
                elif ch in ARABIC_DIGIT_MAP:
                    digits.append(ARABIC_DIGIT_MAP[ch])
                    self._advance()
                elif ch == "_":
                    self._advance()  # فاصل مسموح
                elif ch == "." and "." not in "".join(digits):
                    digits.append(".")
                    self._advance()
                else:
                    break
        if not digits:
            raise LexError("عدد غير صحيح", start_line, start_col)
        text = "".join(digits).replace("_", "")
        if base == 16:
            value = str(int(text, 16))
        elif base == 2:
            value = str(int(text, 2))
        elif base == 8:
            value = str(int(text, 8))
        else:
            value = text
        return Token("NUMBER", value, start_line, start_col)

    def _read_identifier(self) -> Token:
        start_line, start_col = self.line, self.col
        parts = []
        while self.pos < len(self.source):
            ch = self.source[self.pos]
            if _ARABIC_START(ch) or _LATIN_IDENT(ch) or ch.isdigit() or ch in ARABIC_DIGIT_MAP:
                parts.append(ch)
                self._advance()
            else:
                break
        text = "".join(parts)
        if text in KEYWORDS:
            return Token("KEYWORD", text, start_line, start_col)
        return Token("IDENT", text, start_line, start_col)

    def _read_string(self, quote: str) -> Token:
        start_line, start_col = self.line, self.col
        self._advance()  # الاقتباس المفتوح
        parts = []
        while self.pos < len(self.source):
            ch = self.source[self.pos]
            if ch == "\\" and self.pos + 1 < len(self.source):
                esc = self.source[self.pos + 1]
                mapping = {"n": "\n", "t": "\t", "r": "\r", "\\": "\\", '"': '"', "'": "'"}
                parts.append(mapping.get(esc, esc))
                self._advance()
                self._advance()
                continue
            if ch == quote:
                self._advance()
                return Token("STRING", "".join(parts), start_line, start_col)
            if ch == "\n":
                raise LexError("نص غير مغلق", start_line, start_col)
            parts.append(ch)
            self._advance()
        raise LexError("نص غير مغلق", start_line, start_col)
