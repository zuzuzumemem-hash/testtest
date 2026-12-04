# VRBox MR Browser (Android Native Kotlin Prototype)

نسخة تجريبية (MVP) لتحويل نظارة **VR Box** العادية إلى تجربة واقع مختلط (**Mixed Reality**) تشغّل متصفح ويب عائم في الفراغ مع **تتبع اليد بالذكاء الاصطناعي (MediaPipe Hands)** وإيماءة القرص (**Pinch-to-Click & Scroll**).

## المميزات المبنية في هذه النسخة
1. **عرض مجسّم مزدوج (Side-by-Side Stereo):** تقسيم الشاشة لعين يمين وشمال مع إزاحة عمق (Stereo Parallax) وتفعيل العدسة الواسعة (**0.5x Ultrawide**) تلقائياً إذا كان الهاتف يدعمها.
2. **رؤية الواقع (Camera Passthrough):** استخدام CameraX (`RGBA_8888`) لعرض الكاميرا الخلفية كخلفية حية في العينين.
3. **تتبع اليد والقرص (MediaPipe Hand Landmarker):** رصد 21 مفصل لليد على الجهاز بدون إنترنت (~20 FPS لمنع سخونة الهاتف)، مع تنعيم حركة المؤشر (EMA Filter) وتحويل قرصة الإبهام والسبابة إلى ضغط وسحب حقيقي داخل المتصفح.
4. **تثبيت المتصفح في الفراغ (3DoF Head Tracking):** استخدام مستشعر الـ Gyroscope (`TYPE_GAME_ROTATION_VECTOR`) مع زر **توسيط (Recenter)** فوق المتصفح.
5. **متصفح مدمج (Embedded WebView):** يفتح بوابة سريعة لـ YouTube و Google و Spotify Web و Wikipedia مع شريط أدوات عائم.

## خطوات التشغيل في Android Studio
1. فك ضغط ملف `VRBoxMR_Prototype.zip` وافتح المجلد من **Android Studio** (`File -> Open`).
2. تأكد من اتصالك بالإنترنت في أول مرة فقط ليقوم Gradle بتحميل المكتبات وتحميل ملف الذكاء الاصطناعي `hand_landmarker.task` تلقائياً داخل `app/src/main/assets/`.
3. وصّل هاتفك الأندرويد (Android 8.0+ / API 26+) واضغط **Run**.
4. افتح الغطاء الأمامي لنظارة الـ **VR Box** (عشان الكاميرا الخلفية تبان)، وامنح إذن الكاميرا، وابدأ حرّك إيدك قدام النظارة واقرص بالسبابة والإبهام للضغط أو التمرير.
# testtest
# testtest
