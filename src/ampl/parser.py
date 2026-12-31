"""AMPL Compiler — المحلّل النحوي (Parser).

محلل نزولٍ تردّدي يبني AST بناءً على مواصفات النحو في وثيقة التصميم.
"""

from __future__ import annotations

from .ast import (
    Assignment, AssertStmt, BinaryOp, BoolLiteral, ClassDecl, ConstraintStmt,
    Expr, ForStmt, FuncCall, FunctionDecl, Identifier, IfStmt, NumLiteral,
    PrintStmt, Program, ReturnStmt, StrLiteral, UnaryOp, WhileStmt, VarDecl,
)
from .lexer import Lexer, LexError, Token


class ParseError(Exception):
    """خطأ في التحليل النحوي."""

    def __init__(self, message: str, line: int, col: int):
        super().__init__(f"خطأ نحوي عند السطر {line}، العمود {col}: {message}")
        self.message = message
        self.line = line
        self.col = col


class Parser:
    def __init__(self, tokens: list[Token], filename: str = "<ملف>"):
        self.tokens = tokens
        self.filename = filename
        self.pos = 0

    # -- helpers ---------------------------------------------------------------
    def _peek(self, offset: int = 0) -> Token:
        i = self.pos + offset
        if i >= len(self.tokens):
            return self.tokens[-1]
        return self.tokens[i]

    def _advance(self) -> Token:
        tok = self.tokens[self.pos]
        if self.pos < len(self.tokens) - 1:
            self.pos += 1
        return tok

    def _check(self, kind: str, value: str | None = None) -> bool:
        tok = self._peek()
        if tok.kind != kind:
            return False
        if value is not None and tok.value != value:
            return False
        return True

    def _accept(self, kind: str, value: str | None = None) -> Token | None:
        if self._check(kind, value):
            return self._advance()
        return None

    def _expect(self, kind: str, value: str | None = None) -> Token:
        tok = self._peek()
        if tok.kind != kind or (value is not None and tok.value != value):
            wanted = value if value is not None else kind
            raise ParseError(f"توقع '{wanted}' ولكن وُجد '{tok.value or tok.kind}'", tok.line, tok.col)
        return self._advance()

    def _at_keyword(self, *kws) -> bool:
        tok = self._peek()
        return tok.kind == "KEYWORD" and tok.value in kws

    def _eat_newlines(self):
        while self._check("NEWLINE"):
            self._advance()

    # -- البرنامج -----------------------------------------------------------------
    def parse_program(self) -> Program:
        self._eat_newlines()
        program = Program(line=1, col=1)
        while not self._check("EOF"):
            program.statements.append(self._parse_statement())
            self._eat_newlines()
        return program

    # -- العبارات -------------------------------------------------------------------
    def _parse_statement(self):
        tok = self._peek()
        # التعليق/الفارغ
        if tok.kind == "NEWLINE":
            self._advance()
            return None

        # تعريف متغير / ثابت
        if tok.kind == "KEYWORD" and tok.value in ("تعريف", "ثابت", "متغير"):
            return self._parse_var_decl()

        # دالة
        if tok.kind == "KEYWORD" and tok.value == "دالة":
            return self._parse_function_decl()

        # صنف
        if tok.kind == "KEYWORD" and tok.value == "صنف":
            return self._parse_class_decl()

        # تحقق أن
        if tok.kind == "KEYWORD" and tok.value == "تحقق":
            return self._parse_assert()

        # قيد
        if tok.kind == "KEYWORD" and tok.value == "قيد":
            return self._parse_constraint()

        # عرض
        if tok.kind == "KEYWORD" and tok.value == "عرض":
            return self._parse_print()

        # استدعاء (return)
        if tok.kind == "KEYWORD" and tok.value == "استدعاء":
            return self._parse_return()

        # عبارات التحكّم
        if tok.kind == "KEYWORD" and tok.value == "عند":
            return self._parse_if()
        if tok.kind == "KEYWORD" and tok.value == "عندما":
            return self._parse_while()
        if tok.kind == "KEYWORD" and tok.value == "لكل":
            return self._parse_for()

        # تعيين (إعادة تعريف متغير)
        if tok.kind == "IDENT" and self._peek(1).kind == "SYMBOL" and self._peek(1).value == "=":
            return self._parse_assignment()

        # تعبير منفرد
        if tok.kind in ("NUMBER", "STRING", "IDENT", "KEYWORD") or tok.value in ("(",):
            expr = self._parse_expression()
            self._eat_newlines()
            return expr

        raise ParseError(f"عبارة غير متوقعة: '{tok.value or tok.kind}'", tok.line, tok.col)

    def _parse_var_decl(self):
        kw = self._advance()
        name = self._expect("IDENT").value
        # صيغة إعلان النوع فقط: متغير الاسم: نوع
        if self._check("SYMBOL", ":"):
            self._advance()  # :
            declared_type = self._expect("KEYWORD").value
            # صيغة مختلطة: متغير الاسم: نوع = قيمة
            if self._check("SYMBOL", "="):
                self._advance()
                value = self._parse_expression()
                self._eat_newlines()
                return VarDecl(line=kw.line, col=kw.col, name=name, value=value,
                              is_constant=kw.value == "ثابت", declared_type=declared_type)
            self._eat_newlines()
            return VarDecl(line=kw.line, col=kw.col, name=name, value=None,
                          is_constant=kw.value == "ثابت", declared_type=declared_type)
        self._expect("SYMBOL", "=")
        value = self._parse_expression()
        is_const = kw.value == "ثابت"
        declared_type = None
        if self._at_keyword("صحيح", "كسري", "عشري", "مركب", "منطقي", "نص", "مصفوفة", "متجه"):
            declared_type = self._advance().value
        self._eat_newlines()
        return VarDecl(line=kw.line, col=kw.col, name=name, value=value,
                      is_constant=is_const, declared_type=declared_type)

    def _parse_function_decl(self):
        kw = self._advance()  # دالة
        name = self._expect("IDENT").value
        self._expect("SYMBOL", "(")
        params = []
        if not self._check("SYMBOL", ")"):
            while True:
                params.append(self._expect("IDENT").value)
                if not self._accept("SYMBOL", ","):
                    break
        self._expect("SYMBOL", ")")
        self._expect("SYMBOL", "=")
        # جسم الدالة: كتلة من العبارات (تنتهي عند كلمة تعريف لمستوى أعلى)
        body = self._parse_block(is_function_body=True)
        self._eat_newlines()
        return FunctionDecl(line=kw.line, col=kw.col, name=name, params=params, body=body)

    def _parse_class_decl(self):
        kw = self._advance()  # صنف
        name = self._expect("IDENT").value
        fields = []
        methods = []
        self._eat_newlines()
        # جسم الصنف حتى لا نصل إلى تعريف آخر
        while not self._check("EOF") and not self._at_keyword(
            "تعريف", "ثابت", "متغير", "دالة", "صنف", "تحقق", "قيد",
            "عرض", "استدعاء", "عند", "عندما", "لكل",
        ):
            tok = self._peek()
            if tok.kind == "IDENT" and self._peek(1).kind == "SYMBOL" and self._peek(1).value == "=":
                fields.append(self._parse_var_decl())
            elif tok.kind == "KEYWORD" and tok.value == "دالة":
                methods.append(self._parse_function_decl())
            elif tok.kind == "NEWLINE":
                self._advance()
            else:
                raise ParseError(f"جملة غير متوقعة داخل الصنف: '{tok.value or tok.kind}'",
                                 tok.line, tok.col)
        return ClassDecl(line=kw.line, col=kw.col, name=name, fields=fields, methods=methods)

    def _parse_assert(self):
        kw = self._advance()  # تحقق
        self._expect("KEYWORD", "أن")
        cond = self._parse_expression()
        self._eat_newlines()
        return AssertStmt(line=kw.line, col=kw.col, condition=cond)

    def _parse_constraint(self):
        kw = self._advance()  # قيد
        name = None
        # صيغة: قيد اسم_متغير: شرط   أو   قيد شرط
        if self._check("IDENT") and self._peek(1).kind == "SYMBOL" and self._peek(1).value == ":":
            name = self._advance().value
            self._advance()  # :
        cond = self._parse_expression()
        self._eat_newlines()
        return ConstraintStmt(line=kw.line, col=kw.col, name=name, condition=cond)

    def _parse_print(self):
        kw = self._advance()  # عرض
        value = self._parse_expression()
        self._eat_newlines()
        return PrintStmt(line=kw.line, col=kw.col, value=value)

    def _parse_return(self):
        kw = self._advance()  # استدعاء
        value = self._parse_expression() if not self._check("NEWLINE") and not self._check("EOF") else None
        self._eat_newlines()
        return ReturnStmt(line=kw.line, col=kw.col, value=value)

    def _parse_if(self):
        kw = self._advance()  # عند
        cond = self._parse_expression()
        self._expect("KEYWORD", "نفذ")
        body = self._parse_block()
        else_body = []
        if self._accept("KEYWORD", "وإلا"):
            else_body = self._parse_block()
        self._eat_newlines()
        return IfStmt(line=kw.line, col=kw.col, condition=cond, body=body, else_body=else_body)

    def _parse_while(self):
        kw = self._advance()  # عندما
        cond = self._parse_expression()
        # "نفذ" اختياري بعد شرط الحلقة
        self._accept("KEYWORD", "نفذ")
        body = self._parse_block()
        self._eat_newlines()
        return WhileStmt(line=kw.line, col=kw.col, condition=cond, body=body)

    def _parse_for(self):
        kw = self._advance()  # لكل
        # صيغة 1: لكل معرف من تعبير حتى تعبير
        # صيغة 2: لكل من تعبير حتى تعبير (اسم متغير افتراضي)
        if self._check("KEYWORD", "من"):
            var = "عنصر"
            self._advance()  # استهلاك "من"
        else:
            var = self._expect("IDENT").value
            self._expect("KEYWORD", "من")
        start = self._parse_expression()
        self._expect("KEYWORD", "حتى")
        end = self._parse_expression()
        # "نفذ" اختياري بعد نطاق الحلقة
        self._accept("KEYWORD", "نفذ")
        body = self._parse_block()
        self._eat_newlines()
        return ForStmt(line=kw.line, col=kw.col, var=var, start=start, end=end, body=body)

    def _parse_block(self, is_function_body: bool = False) -> list:
        """كتلة من العبارات حتى نصل إلى كلمة مفتاحية أو نهاية.

        في كتلة دالة (is_function_body=True): تنتهي الكتلة عند كلمات التعريف
        فقط (تعريف، ثابت، متغير، دالة، صنف). في كتلة تحكّم (if/while/for):
        تنتهي عند أي كلمة مفتاحية لمستوى أعلى.
        """
        block = []
        self._eat_newlines()
        # الكلمات المفتاحية التي تفتح عبارة جديدة من مستوى أعلى
        top_keywords = ("تعريف", "ثابت", "متغير", "دالة", "صنف",
                        "تحقق", "قيد", "عند", "عندما", "لكل")
        while True:
            self._eat_newlines()
            tok = self._peek()
            if tok.kind == "EOF":
                break
            if tok.kind == "NEWLINE":
                break
            # إذا وصلنا إلى كلمة مفتاحية تنتهي بها الكتلة (مثل وإلا، حتى)
            if tok.kind == "KEYWORD" and tok.value in ("وإلا", "حتى"):
                break
            # كلمات مفتاحية تفتح عبارة جديدة من مستوى أعلى — تنهي الكتلة
            if tok.kind == "KEYWORD" and tok.value in top_keywords:
                if is_function_body:
                    # في جسم الدالة، كلمات التعريف فقط تنهي الكتلة
                    if tok.value in ("تعريف", "ثابت", "متغير", "دالة", "صنف"):
                        break
                    # كلمات التحكّم والتحقق تبقى داخل جسم الدالة
                else:
                    break
            stmt = self._parse_statement()
            if stmt is None:
                continue
            block.append(stmt)
            # الكتلة تنتهي بعد عبارة واحدة، إلا إذا كانت السطر التالي جزءاً من نفس الكتلة
            self._eat_newlines()
            nxt = self._peek()
            if nxt.kind == "NEWLINE":
                continue
            if nxt.kind == "KEYWORD" and nxt.value in top_keywords + ("وإلا", "حتى"):
                if is_function_body and nxt.value not in ("تعريف", "ثابت", "متغير", "دالة", "صنف"):
                    # كلمات التحكّم تبقى داخل جسم الدالة
                    pass
                else:
                    break
            if nxt.kind == "IDENT":
                continue  # تعيين متتابع في الكتلة
            if nxt.kind == "EOF":
                break
            break
        return block

    def _parse_assignment(self):
        name_tok = self._advance()
        self._expect("SYMBOL", "=")
        value = self._parse_expression()
        self._eat_newlines()
        return Assignment(line=name_tok.line, col=name_tok.col, name=name_tok.value, value=value)

    # -- التعبيرات --------------------------------------------------------------------
    def _parse_expression(self) -> Expr:
        return self._parse_logical()

    def _parse_logical(self) -> Expr:
        expr = self._parse_comparison()
        while self._at_keyword("و", "أو"):
            op = self._advance().value
            right = self._parse_comparison()
            expr = BinaryOp(op="و" if op == "و" else "أو", left=expr, right=right,
                           line=expr.line, col=expr.col)
        return expr

    def _parse_comparison(self) -> Expr:
        expr = self._parse_additive()
        while True:
            op = self._peek_cmp_op()
            if op is None:
                break
            op_tokens = self._consume_cmp_op()
            right = self._parse_additive()
            expr = BinaryOp(op=op, left=expr, right=right,
                           line=expr.line, col=op_tokens[0].line)
        return expr

    def _peek_cmp_op(self) -> str | None:
        tok = self._peek()
        if tok.kind == "SYMBOL":
            if tok.value in ("=", "≠", "<", ">", "≤", "≥"):
                return tok.value
        # كلمات عربية للمقارنة (قد تكون مركبة مثل "أكبر من أو يساوي")
        if tok.kind == "KEYWORD" and tok.value in ("أكبر", "أصغر", "يساوي"):
            if tok.value == "أكبر":
                if self._peek(1).kind == "KEYWORD" and self._peek(1).value == "من":
                    if self._peek(2).kind == "KEYWORD" and self._peek(2).value == "أو" and \
                       self._peek(3).kind == "KEYWORD" and self._peek(3).value == "يساوي":
                        return "≥"
                    return ">"
                return ">"
            if tok.value == "أصغر":
                if self._peek(1).kind == "KEYWORD" and self._peek(1).value == "من":
                    if self._peek(2).kind == "KEYWORD" and self._peek(2).value == "أو" and \
                       self._peek(3).kind == "KEYWORD" and self._peek(3).value == "يساوي":
                        return "≤"
                    return "<"
                return "<"
            if tok.value == "يساوي":
                return "="
        if tok.kind == "KEYWORD" and tok.value == "لا" and \
           self._peek(1).kind == "KEYWORD" and self._peek(1).value == "يساوي":
            return "≠"
        return None

    def _consume_cmp_op(self) -> list:
        """استهلاك عامل المقارنة (قد يتكوّن من عدة رموز)."""
        start = self._peek()
        tokens = [self._advance()]
        # استهلاك "من" و"أو" "يساوي" بعد أكبر/أصغر
        if tokens[0].kind == "KEYWORD" and tokens[0].value in ("أكبر", "أصغر"):
            if self._check("KEYWORD", "من"):
                tokens.append(self._advance())
                if self._check("KEYWORD", "أو") and self._peek(1).kind == "KEYWORD" and \
                   self._peek(1).value == "يساوي":
                    tokens.append(self._advance())
                    tokens.append(self._advance())
        # استهلاك "لا يساوي"
        if tokens[0].kind == "KEYWORD" and tokens[0].value == "لا":
            tokens.append(self._advance())
        return tokens

    def _parse_additive(self) -> Expr:
        expr = self._parse_multiplicative()
        while True:
            tok = self._peek()
            if tok.kind == "SYMBOL" and tok.value in ("+", "-"):
                self._advance()
                right = self._parse_multiplicative()
                expr = BinaryOp(op=tok.value, left=expr, right=right,
                               line=expr.line, col=expr.col)
            else:
                break
        return expr

    def _parse_multiplicative(self) -> Expr:
        expr = self._parse_power()
        while True:
            tok = self._peek()
            if tok.kind == "SYMBOL" and tok.value in ("×", "*", "÷", "/", "%"):
                self._advance()
                right = self._parse_power()
                if tok.value in ("×", "*"):
                    op = "×"
                elif tok.value in ("÷", "/"):
                    op = "÷"
                else:
                    op = "%"
                expr = BinaryOp(op=op, left=expr, right=right, line=expr.line, col=expr.col)
            elif tok.kind == "KEYWORD" and tok.value == "ضرب":
                self._advance()
                right = self._parse_power()
                expr = BinaryOp(op="×", left=expr, right=right, line=expr.line, col=expr.col)
            elif tok.kind == "KEYWORD" and tok.value == "نسبة":
                self._advance()
                right = self._parse_power()
                expr = BinaryOp(op="÷", left=expr, right=right, line=expr.line, col=expr.col)
            else:
                break
        return expr

    def _parse_power(self) -> Expr:
        base = self._parse_unary()
        if self._check("SYMBOL", "^"):
            self._advance()
            exp = self._parse_power()
            return BinaryOp(op="^", left=base, right=exp, line=base.line, col=base.col)
        return base

    def _parse_unary(self) -> Expr:
        if self._check("SYMBOL", "-") or self._check("SYMBOL", "+"):
            op = self._advance().value
            operand = self._parse_unary()
            return UnaryOp(op=op, operand=operand, line=operand.line, col=operand.col)
        if self._at_keyword("لا"):
            self._advance()
            operand = self._parse_unary()
            return UnaryOp(op="لا", operand=operand, line=operand.line, col=operand.col)
        return self._parse_atom()

    def _parse_atom(self) -> Expr:
        tok = self._peek()
        if tok.kind == "NUMBER":
            self._advance()
            return NumLiteral(value=tok.value, line=tok.line, col=tok.col)
        if tok.kind == "STRING":
            self._advance()
            return StrLiteral(value=tok.value, line=tok.line, col=tok.col)
        if tok.kind == "IDENT":
            self._advance()
            name = tok.value
            # استدعاء دالة
            if self._check("SYMBOL", "("):
                self._advance()
                args = []
                if not self._check("SYMBOL", ")"):
                    while True:
                        args.append(self._parse_expression())
                        if not self._accept("SYMBOL", ","):
                            break
                self._expect("SYMBOL", ")")
                return FuncCall(name=name, args=args, line=tok.line, col=tok.col)
            return Identifier(name=name, line=tok.line, col=tok.col)
        if tok.kind == "KEYWORD" and tok.value == "لا":
            # تعامل كعامل نفي داخل العامل
            self._advance()
            operand = self._parse_atom()
            return UnaryOp(op="لا", operand=operand, line=operand.line, col=operand.col)
        if tok.kind == "KEYWORD" and tok.value in ("مصفوفة", "متجه"):
            # بناء مصفوفة: مصفوفة[2×3] أو مصفوفة(1, 2, 3)
            kind = self._advance().value
            if self._check("SYMBOL", "["):
                self._advance()
                dims = self._parse_expression()
                self._expect("SYMBOL", "]")
                return FuncCall(name="مصفوفة_أبعاد", args=[dims], line=tok.line, col=tok.col)
            if self._check("SYMBOL", "("):
                self._advance()
                args = []
                if not self._check("SYMBOL", ")"):
                    while True:
                        args.append(self._parse_expression())
                        if not self._accept("SYMBOL", ","):
                            break
                self._expect("SYMBOL", ")")
                return FuncCall(name="متجه" if kind == "متجه" else "مصفوفة", args=args,
                             line=tok.line, col=tok.col)
            raise ParseError("بناء المصفوفة غير صحيح", tok.line, tok.col)
        if tok.kind == "SYMBOL" and tok.value == "(":
            self._advance()
            expr = self._parse_expression()
            self._expect("SYMBOL", ")")
            return expr
        raise ParseError(f"عامل غير متوقع: '{tok.value or tok.kind}'", tok.line, tok.col)


def parse(source: str, filename: str = "<ملف>") -> Program:
    """التحليل الكامل: نص → رموز → AST."""
    lexer = Lexer(source, filename)
    tokens = lexer.tokenize()
    parser = Parser(tokens, filename)
    return parser.parse_program()
