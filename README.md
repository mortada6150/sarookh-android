# صاروخ للأندرويد

تطبيق بيحمّل الفيديو والملفات من أي لينك. شاركله لينك من أي تطبيق، أو الصقه جواه. الجودة الأساسية هي الأعلى، وتقدر تغيّرها.

**التنزيل:** من صفحة [Releases](https://github.com/mortada6150/sarookh-android/releases). ملف `arm64-v8a` لمعظم التليفونات، و`armeabi-v7a` للقديمة. محتاج أندرويد 8 أو أحدث.

المحتوى المحمي (DRM) والخاص مش بينزل. حمّل بس اللي ليك حق تحمله.

## للمطور
- البناء: `./gradlew :app:assembleDebug`
- إصدار جديد: غيّر `versionCode` و`versionName` في `app/build.gradle.kts`، وبعدها ارفع tag زي `v1.0.1`. محتاج السرّين `KEYSTORE_BASE64` و`KEY_PASSWORD` في إعدادات المستودع.
- كل الإصدارات لازم تتوقّع بنفس المفتاح، وإلا التحديث مش هيركب فوق القديم.

الكود برخصة GPL-3.0 لأنه بيستخدم [youtubedl-android](https://github.com/JunkFood02/youtubedl-android). الخط Cairo برخصة OFL.
