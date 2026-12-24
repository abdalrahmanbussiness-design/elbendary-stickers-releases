# ستيكرات البنداري — تطبيق الأندرويد (النسخة الكاملة)

Kotlin + Material 3، متوافق مع مواصفات واتساب الرسمية (512×512 WebP أقل من 100KB + أيقونة 96×96).

## المميزات
- مشاركة من أي تطبيق (Share Intent) لصورة أو فيديو أو لينك.
- «هات من لينك سوشيال» عن طريق سيرفر yt-dlp شخصي (مجلد `server` في الحزمة، ريبو منفصل: `elbendary-ytdlp-server`)، والرابط بيتحفظ من زرار ⚙️.
- قص بداية/نهاية الفيديو وسحب الصوت من الفترة المحددة (MediaExtractor/MediaMuxer).
- إضافة صوت من الجهاز أو تسجيل مايك، مع معاينة ▶️.
- إطار أبيض اختياري حوالين الستيكر.
- باكات متعددة (+ باك)، وضغط WebP تلقائي تحت 100KB.
- زرار «أضف الباك إلى واتساب» عبر ContentProvider.

## الـAPK
- بيتنزّل من صفحة **Releases** (`elbendary-stickers-<version>.apk`).
- أي push على `main` بيبني نسخة موقّعة وبيعمل Release جديد تلقائي عبر GitHub Actions (المفاتيح في أسرار الريبو: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
- للبناء محلياً: `gradle assembleRelease` مع نفس متغيرات البيئة `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

الباكج: `com.elbendary.stickers` — ده مشروع مختلف عن تطبيق الستيكرات القديم (`com.bendary.soundstickers`)، يعني بيتثبت جنبه.
