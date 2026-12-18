<div dir="rtl">

# KUVA VPN — نسخه‌ی دسکتاپ

[![نسخه](https://img.shields.io/badge/نسخه-1.4.1-blue)]()
[![پلتفرم](https://img.shields.io/badge/ویندوز-10%2F11-lightgrey)]()
[![لایسنس](https://img.shields.io/badge/لایسنس-GPL--3.0-green)](LICENSE)

**[English](README.md) | فارسی**

KUVA VPN یک کلاینت VPN متن‌باز و چندموتوره برای ویندوز است که با Kotlin
Multiplatform و Compose برای دسکتاپ ساخته شده. سه موتور تونل مستقل را به‌همراه
خود دارد و همه‌ی ترافیک سیستم را از یک آداپتور TUN عبور می‌دهد.

> این نسخه، پورت دسکتاپی اپ اندروید KUVAVpn است — همان UI، همان ViewModelها،
> همان تنظیمات، روی JVM ویندوز.

## ویژگی‌ها

- **سه موتور، یک کلاینت**
  - **Xray** — اجرای کامل Xray-core: VLESS / VMess / Trojan / Shadowsocks،
    سابسکریپشن، کانفیگ خام JSON و قوانین روتینگ دلخواه
  - **URnetwork** — شبکه‌ی ارائه‌دهنده‌ی مبتنی بر Go با انتخاب کشور خروجی
  - **KUVA Swift** — هسته‌ی aether: خانواده‌ی WARP با MASQUE، WireGuard و GOOL
    (خروجی تضمینی غیرایران)، با زنجیره‌ی اختیاری Psiphon و حالت رِوِرس
- **تونل TUN سراسری** (wintun) — همه‌ی برنامه‌ها پوشش داده می‌شوند؛ بدون
  تنظیم پروکسی تک‌تک اپ‌ها
- **بای‌پس ایران** — ترافیک IPهای ایرانی (بانک‌ها، دولت، CDNهای داخلی) مستقیم
  می‌رود؛ بقیه از تونل عبور می‌کند
- **مسدودسازی QUIC** — udp/443 روی تونل بسته می‌شود تا مرورگر بی‌درنگ به
  HTTP/2 برگردد و درگیر مکث نشود
- **نوار پیشرفت زنده** — پیشرفت مرحله‌به‌مرحله برای هر سه موتور
- **تری‌آیکون کامل** — منوی تری با پرچم کشورها و اتصال/قطع سریع
- **بوت سریع** — اپ زیر ۴ ثانیه آماده است
- **رابط دوزبانه فارسی/انگلیسی**، جست‌وجوی کانفیگ رایگان و بیشتر

## دانلود

نصب‌کننده‌ی آخر (`KUVA VPN-1.4.1.msi`) را از صفحه‌ی
[Releases](https://github.com/kuva-project/Kuva-Desktop/releases) بگیرید.

MSI همه‌ی باینری‌های موتور را به‌همراه دارد — نیازی به دانلود جداگانه نیست.

## ساخت از سورس

پیش‌نیازها: **ویندوز 10/11** و **JDK 21** (Temurin توصیه می‌شود).

```powershell
# اجرا از سورس
.\gradlew.bat :composeApp:run

# ساخت نصب‌کننده MSI
.\gradlew.bat :composeApp:packageDistributionForCurrentOS
# خروجی: composeApp\build\compose\binaries\main\msi\
```

باینری‌های موتورها (Xray، aether، هسته‌ی URnet، tun2socks، wintun) از قبل در
`composeApp/src/jvmMain/resources/engines/` قرار دارند و در اولین اجرا به
`%USERPROFILE%\.kuva-vpn\engines\` استخراج می‌شوند.

## ساختار پروژه

```
composeApp/src/jvmMain/kotlin/com/kuva/vpn/          سورس اپ (پورت‌شده از اندروید)
composeApp/src/jvmMain/kotlin/android|androidx|...   شیم‌های دسکتاپ دست‌نویس
composeApp/src/jvmMain/resources/engines/            باینری‌های موتورها
docs/PROJECT-HANDOFF.md                              معماری و موارد باز
```

Kotlin 2.0.21 · Compose Multiplatform 1.7.3 · Gradle 8.11.1 · JDK 21.

تزریق وابستگی دستی در `com/kuva/vpn/di/DesktopGraph.kt` انجام می‌شود
(جایگزین Hilt در دسکتاپ).

## قدردانی و اجزای ثالث

- [Xray-core](https://github.com/XTLS/Xray-core) — تیم XTLS
- [Aether](https://github.com/nicepkg/aether) نسخه‌ی 2.5.0 (هسته‌ی KUVA Swift) — AGPL-3.0، همراه با lyrebird و psiphon-tunnel-core
- [URnetwork](https://github.com/bringyour) SDK
- [tun2socks](https://github.com/eycorsican/go-tun2socks) · [wintun](https://www.wintun.net/)

متن کامل لایسنس‌ها همراه اپ عرضه می‌شود (پوشه‌ی `LICENSES/` کنار هر موتور پس
از استخراج، و `composeApp/src/jvmMain/resources/engines/swift/LICENSES/` در ریپو).

## لایسنس

این پروژه تحت [GPL نسخه‌ی ۳ گنو](LICENSE) منتشر می‌شود. موتورهای ثالثِ باندل‌شده
لایسنس خودشان را حفظ می‌کنند (Xray: MPL-2.0 · Aether: AGPL-3.0 · wintun: سبک
GPL-2.0 · SDK شبکه‌ی UR: طبق مخزن خودش) — اعلان‌هایشان عیناً کنار باینری‌ها همراه است.

## سلب مسئولیت

KUVA VPN ابزاری شبکه‌ای و بی‌طرف است. مسئولیت پایبندی به قوانین حوزه‌ی
اختصاصی شما هنگام استفاده از آن با خودتان است.

</div>
