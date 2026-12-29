# MGZ Guard — ضغط الملفات وحمايتها بكلمة سر (أندرويد)

تطبيق أندرويد حقيقي يضغط ملفاتك في أرشيف واحد، ويحميه بكلمة سر بمفتاح مشتق
ومصادقة على كل بايت. التطبيق يُبنى ويُختبر ويُوقَّع ويُصدر كـ APK تلقائياً على
GitHub Actions، ومنطق الأرشيف النقي موصوف ومختبر بلغة **Mathlog**.

| | |
|---|---|
| التطبيق | MGZ Guard 1.0.0 · `com.tuta.mgzguard` · أندرويد 8.0+ (minSdk 26) |
| الحزمة الناتجة | `MgzGuard-1.0.0-release.apk` (موقّعة) |
| الصيغة | `.mgz` = MGZ1 (AES-256-CTR + HMAC-SHA256)، أو `.zip` قياسي بدون كلمة سر |
| البناء | [`MGZ Guard — build & test`](.github/workflows/android.yml) على GitHub Actions |

## 1. تحميل التطبيق

* من صفحة الإصدارات: **<https://github.com/tutasaoudi/tutaarena/releases/tag/mgzguard-v1.0.0>**
  → نزّل `MgzGuard-1.0.0-release.apk`.
* أو من مخرجات التشغيل: `Actions → MGZ Guard — build & test → آخر تشغيل → Artifacts → mgzguard-apk`.

التثبيت: افتح ملف APK على الهاتف واسمح بـ «تثبيت من مصدر غير معروف» لهذا الملف
فحسب (أندرويد يطلب ذلك لأي APK لا يأتي من المتجر).

## 2. الميزات

* **اختيار عدة ملفات** عبر منتقي النظام (SAF) — لا أذونات تخزين مطلوبة إطلاقاً.
* **أربعة مستويات ضغط**: تخزين (0)، سريع (1)، متوازن (6)، أقصى (9).
* **حماية بكلمة سر**: حقلان (كلمة + تأكيد)، إظهار/إخفاء، مؤشّر قوة، ومنع
  المتابعة قبل تحقّق الشروط.
* **بدون كلمة سر = ZIP قياسي** يفتح على الحاسوب مباشرة.
* **تقدّم حقيقي** بالنسبة المئوية والحجم، ثم بطاقة نتيجة تعرض عدد الملفات،
  الحجم قبل/بعد، نسبة التوفير، وبصمة SHA-256 للأرشيف، مع زر مشاركة.
* **فك الضغط**: يتعرّف تلقائياً على `.mgz` و`.zip`، يطلب كلمة السر عند الحاجة،
  ويستخرج إلى مجلد من اختيارك مع التحقق من البصمة **قبل** كتابة أي ملف.
* واجهة عربية من اليمين إلى اليسار، Material 3، وضع ليلي تلقائي، وأيقونة تكيّفية.

## 3. كيف يعمل (باختصار)

```
ملفات المستخدم → ZIP/DEFLATE (مستوى 0..9) → AES-256-CTR → [ترويسة ‖ حمولة ‖ HMAC]
```

* المفتاح: `PBKDF2-HMAC-SHA256(كلمة السر, ملح عشوائي 16 بايت, 210,000 دورة, 64 بايت)`
  → 32 بايت للتشفير و32 بايت للمصادقة (مفتاحان مستقلّان).
* المصادقة: `HMAC-SHA256` على (الترويسة ‖ الحمولة) — Encrypt-then-MAC.
* الفك: تُتحقّق البصمة في زمن ثابت قبل فكّ أي شيء؛ كلمة سر خاطئة أو بايت معدّل
  = رفض تام.
* التفاصيل الكاملة في [`docs/FORMAT.md`](docs/FORMAT.md).

## 4. البنية

```
android/                        مشروع أندرويد (Kotlin + Jetpack Compose)
  app/src/main/java/com/tuta/mgzguard/
    core/                       المحرّك: MgzFormat, MgzPacker, MgzUnpacker, MgzKeys, MgzStreams
    platform/SafSupport.kt      تكييف SAF (اختيار الملفات، مجلد الهدف)
    ui/ArchiveApp.kt, Theme.kt  الواجهة
  app/src/test/java/...         اختبارات JVM للصيغة والتشفير (بدون محاكي)
  ci/build.sh                   سكربت البناء الكامل (SDK + Gradle + اختبارات + APK)
.github/workflows/android.yml   الاختبارات + البناء + الإصدار + رفع الـAPK
mathlog/                        لغة Mathlog (نسخة داخلية مصحّحة) — انظر mathlog/PATCHES.md
  apps/mgzip_core.mlog          منطق MGZ النقي بلغة Mathlog + اختبار يثبّته
docs/FORMAT.md                  مواصفة صيغة MGZ1
```

## 5. البناء

### على GitHub Actions (المستخدم فعلياً)

كل دفعة (push) تلمس `android/**` أو `mathlog/**` تُشغّل:

1. `mathlog`: `cargo test` لكل اختبارات اللغة + تشغيل `apps/mgzip_core.mlog`.
2. `build`: تنزيل Gradle 8.9، تثبيت Android SDK 34، تشغيل اختبارات الوحدة،
   توليد مفتاح توقيع، ثم `assembleDebug` و`assembleRelease`.
3. رفع `mgzguard-apk` كـ Artifact وإرفاق الـAPK بإصدار `mgzguard-v1.0.0`.

### على جهازك

```bash
cd android
./gradlew :app:testDebugUnitTest   # اختبارات الصيغة والتشفير (JVM)
./gradlew :app:assembleDebug       # APK للتجربة
```

أو افتح مجلد `android/` في Android Studio (Koala أو أحدث) واضغط Run.

للحصول على نسخة موقّعة محلياً، أنشئ مفتاحاً ومرّر متغيّرات البيئة:

```bash
keytool -genkeypair -keystore my.keystore -storepass ... -keyalg RSA -keysize 2048 \
        -validity 10000 -alias mgzguard -dname "CN=MGZ Guard"
export MGZ_KEYSTORE=$PWD/my.keystore MGZ_STORE_PASSWORD=... MGZ_KEY_ALIAS=mgzguard MGZ_KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

## 6. الاختبارات

`android/app/src/test/java/com/tuta/mgzguard/ArchiveRoundTripTest.kt` (JVM، بلا محاكي):

| الاختبار | ما يثبته |
|---|---|
| `plainArchiveIsAStandardZip` | الأرشيف بلا كلمة سر يُقرأ بمُحلّل ZIP عادي |
| `encryptedArchiveRoundTripsAndHidesThePayload` | دورة كاملة + أن الأسماء لا تظهر في البايتات |
| `saltAndIvAreFreshForEveryArchive` | عشوائية الملح والـIV لكل عملية |
| `wrongPasswordIsRejectedBeforeAnyPlaintext` | لا يُستدعى `sink` إطلاقاً عند كلمة سر خاطئة |
| `flippedCiphertextByteIsDetected` | تعديل بايت واحد يُكشف |
| `truncatedArchiveIsDetected` / `corruptedHeaderCrcIsDetected` | القطع وتلف الترويسة |
| `compressionShrinksRepetitiveData` | الضغط فعلي (أقل من ربع الحجم) |
| `incompressibleDataSurvivesAllLevels` | مستويات 0/1/6/9 سليمة |
| `duplicateAndUnicodeNamesStayDistinct` | الأسماء العربية والتكرار و`../` |
| `progressNeverExceedsTheTotal` | التقدّم رتيب ولا يتجاوز الكل |

`mathlog/tests/mgzip_core.rs` يثبّت مخرجات منطق MGZ المكتوب بـ Mathlog.

## 7. Mathlog

المطلوب كان تطبيقاً «بلغة Mathlog بعد تصحيح أخطائها». الحالة الحقيقية:

* Mathlog لغة Rust بايت‑كود/مفسّر بـ MIR backend لـ C/JS/Rust/WASM/C#، **وليست
  فيها بعد أهداف أندرويد** (README الأصلي يذكر أندرويد كخطوة لاحقة عبر .NET MAUI).
* لذلك: **واجهة وطبقة الإدخال/الإخراج والتشفير المباشر بـ Kotlin** (المكان الوحيد
  الذي يملك `Cipher`/`ZipOutputStream` على أندرويد)، و**كل القرارات النقية** —
  تسمية المدخلات، معالجة التصادم، صياغة الأحجام، تقييم كلمة السر، قواعد قبول
  الترويسة، والبحث عن أطول تطابق LZ77 — مكتوبة بلغة Mathlog ومختبرة في CI.
* أخطاء Mathlog التي صُحّحت (مع الاختبارات) موثّقة في
  [`mathlog/PATCHES.md`](mathlog/PATCHES.md).

## 8. حدود معروفة

* الضغط والتشفير يتدفّقان، لكن `MgzPacker` يقرأ كل ملف مرة واحدة؛ لا ضغط مجلدات
  كاملة بعد (اختيار عدة ملفات فقط).
* لا استئناف للعمليات الطويلة عند إغلاق التطبيق.
* لا فكّ لـZIP المشفّر التقليدي (ZipCrypto/AES-ZIP) — الصيغة المدعومة للملفات
  المشفّرة هي MGZ1 فقط؛ ملفات ZIP العادية (غير المشفّرة) مدعومة.
* التطبيق غير منشور على Google Play؛ التوزيع عبر GitHub Releases.

## 9. الأمان

الكود مفتوح، والتصميم مذكور أعلاه لتتمكّن من مراجعته. لا توجد خادمات ولا
إرسال بيانات: كل شيء يُنفّذ على الجهاز. إن فقدت كلمة السر فلا سبيل لاستعادة
المحتوى — هذا هو الغرض من التشفير، لا عيب فيه.
