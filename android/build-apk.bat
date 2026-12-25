@echo off
chcp 65001 > nul
echo ====================================================
echo  PhonePro Mobile Companion - تجميع تطبيق الأندرويد APK
echo ====================================================

if exist "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot" (
    set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
) else if exist "D:\android studio\jbr" (
    set "JAVA_HOME=D:\android studio\jbr"
)

echo استخدام JAVA_HOME: %JAVA_HOME%
echo جارٍ بناء حزمة APK (assembleDebug)...

call gradlew.bat assembleDebug

if %ERRORLEVEL% equ 0 (
    echo.
    echo ====================================================
    echo  تم إنشاء التطبيق بنجاح!
    echo  مسار الـ APK الناتج:
    echo  app\build\outputs\apk\debug\app-debug.apk
    echo ====================================================
) else (
    echo.
    echo حدث خطأ أثناء البناء. يرجى مراجعة الرسائل أعلاه.
)

pause
