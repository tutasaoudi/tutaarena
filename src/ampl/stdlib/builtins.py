"""AMPL Standard Library — السجل المركزي للدوال الداخلية (Builtins).

كل دالة داخلية مسجّلة باسمها العربي، وتوقيعه (عدد الحجج)، وتوثيقها.
يستخدمه الـ Analyzer لفحص عدد الحجج، والـ VM لتنفيذ الاستدعاءات.
"""

from __future__ import annotations

from . import math_std, text_std, array_std, algo_std, fs_std, time_std, crypto_std


# (الدالة, عدد الحجج, الوثيقة)
# عدد الحجج -1 يعني عدد متغير (variadic)
BUILTINS: dict[str, tuple] = {
    # -- الرياضيات --
    "جذر": (math_std.sqrt, 1, "الجذر التربيعي (دقيق للمربعات الكاملة)"),
    "جيب": (math_std.sin, 1, "جيب الزاوية"),
    "جيب_تمام": (math_std.cos, 1, "جيب التمام"),
    "ظل": (math_std.tan, 1, "ظل الزاوية"),
    "جيب_معكوس": (math_std.asin, 1, "جيب معكوس"),
    "جيب_تمام_معكوس": (math_std.acos, 1, "جيب التمام المعكوس"),
    "لوغاريتم": (math_std.log, 1, "اللوغاريتم الطبيعي (بحدد أساس ثانوي)"),
    "أسي": (math_std.exp, 1, "الدالة الأسية e^x"),
    "باي": (math_std.pi, 0, "ثابت π"),
    "عدد_أويلر": (math_std.e, 0, "ثابت e"),
    "غاما": (math_std.gamma, 1, "دالة غاما"),
    "قاسم_مشترك_أكبر": (math_std.gcd, 2, "القاسم المشترك الأكبر"),
    "مضاعف_مشترك_أصغر": (math_std.lcm, 2, "المضاعف المشترك الأصغر"),
    "عاملية": (math_std.factorial, 1, "عاملية العدد"),
    "قيمة_مطلقة": (math_std.abs_, 1, "القيمة المطلقة"),
    "أرضية": (math_std.floor, 1, "الجزء الصحيح السفلي"),
    "سقف": (math_std.ceil, 1, "الجزء الصحيح العلوي"),
    "تقريب": (math_std.round_, 1, "التقريب إلى أقرب عدد صحيح"),
    "إشارة": (math_std.sign, 1, "إشارة العدد"),
    "أولي": (math_std.is_prime, 1, "اختبار الأولية"),
    "زوجي": (math_std.is_even, 1, "اختبار الزوجية"),
    "فردي": (math_std.is_odd, 1, "اختبار الفردية"),
    "راديان_إلى_درجات": (math_std.degrees, 1, "تحويل راديان إلى درجات"),
    "درجات_إلى_راديان": (math_std.radians, 1, "تحويل درجات إلى راديان"),
    "اشتقاق": (math_std.derivative, 2, "اشتقاق رمزي"),
    "تكامل": (math_std.integral, 2, "تكامل رمزي"),

    # -- النصوص --
    "طول_نص": (text_std.length, 1, "طول النص"),
    "ضم": (text_std.concat, -1, "ضمّ نصوص"),
    "جزء_نص": (text_std.substring, 2, "جزء من النص"),
    "استبدال": (text_std.replace, 3, "استبدال نص داخل نص"),
    "كبير": (text_std.upper, 1, "أحرف كبيرة"),
    "صغير": (text_std.lower, 1, "أحرف صغيرة"),
    "تجريد": (text_std.trim, 1, "إزالة الفراغات"),
    "تقسيم_نص": (text_std.split, 2, "تقسيم نص"),
    "ضم_عناصر": (text_std.join, 2, "ضمّ قائمة نصوص"),
    "يبدأ_بـ": (text_std.starts_with, 2, "هل يبدأ النص بـ..."),
    "ينتهي_بـ": (text_std.ends_with, 2, "هل ينتهي النص بـ..."),
    "يحتوي": (text_std.contains, 2, "هل يحتوي النص على..."),
    "موضع": (text_std.index_of, 2, "موضع أول ظهور"),
    "تكرار": (text_std.repeat, 2, "تكرار نص"),
    "إلى_نص": (text_std.to_string, 1, "تحويل إلى نص"),
    "إلى_عدد": (text_std.to_number, 1, "تحويل نص إلى عدد"),

    # -- المصفوفات والمتجهات --
    "طول_متجه": (array_std.length, 1, "طول المتجه"),
    "عنصر": (array_std.get, 2, "عنصر المتجه بمؤشر"),
    "تعيين": (array_std.set, 3, "تعيين عنصر المتجه"),
    "إضافة": (array_std.push, 2, "إضافة عنصر للمتجه"),
    "إزالة": (array_std.pop, 1, "إزالة آخر عنصر"),
    "مجموع_متجه": (array_std.sum_, 1, "مجموع عناصر المتجه"),
    "أدنى": (array_std.min_, 1, "أدنى عنصر"),
    "أعلى": (array_std.max_, 1, "أعلى عنصر"),
    "عكس_متجه": (array_std.reverse, 1, "عكس المتجه"),
    "متتالية": (array_std.range_, 1, "متجه قيم متتالية"),
    "متجه": (array_std.make_vector, -1, "بناء متجه"),
    "ضرب_نقطي": (array_std.dot, 2, "الضرب النقطي"),
    "ضرب_مصفوفي": (array_std.matrix_mul, 2, "الضرب المصفوفي"),

    # -- الخوارزميات --
    "ترتيب": (algo_std.sort_, 1, "ترتيب تصاعدي"),
    "ترتيب_تنازلي": (algo_std.sort_desc, 1, "ترتيب تنازلي"),
    "بحث_ثنائي": (algo_std.binary_search, 2, "بحث ثنائي"),
    "بحث_خطي": (algo_std.linear_search, 2, "بحث خطي"),
    "فريد": (algo_std.unique, 1, "إزالة التكرارات"),
    "عدد_ظهور": (algo_std.count, 2, "عدد مرات الظهور"),
    "متوسط": (algo_std.mean, 1, "المتوسط الحسابي"),

    # -- الملفات --
    "قراءة_ملف": (fs_std.read_file, 1, "قراءة ملف"),
    "كتابة_ملف": (fs_std.write_file, 2, "كتابة ملف"),
    "إضافة_ملف": (fs_std.append_file, 2, "إضافة إلى ملف"),
    "ملف_موجود": (fs_std.exists, 1, "وجود ملف"),
    "حذف_ملف": (fs_std.delete_file, 1, "حذف ملف"),
    "حجم_ملف": (fs_std.file_size, 1, "حجم ملف"),
    "قائمة_ملفات": (fs_std.list_dir, 1, "قائمة ملفات دليل"),

    # -- الوقت --
    "وقت_حالي": (time_std.now, 0, "الوقت الحالي"),
    "طابع_زمني": (time_std.now_timestamp, 0, "طابع زمني"),
    "سنة_حالية": (time_std.year, 0, "السنة الحالية"),
    "شهر_حالي": (time_std.month, 0, "الشهر الحالي"),
    "يوم_حالي": (time_std.day, 0, "اليوم الحالي"),

    # -- التشفير --
    "تجزئة": (crypto_std.sha256, 1, "تجزئة SHA-256"),
    "تجزئة_مختصرة": (crypto_std.sha1, 1, "تجزئة SHA-1"),
}


def get_builtin(name: str):
    """إرجاع (دالة، arity، وثيقة) للدالة الداخلية، أو None."""
    return BUILTINS.get(name)


def is_builtin(name: str) -> bool:
    return name in BUILTINS


def builtin_names() -> list[str]:
    return sorted(BUILTINS.keys())
