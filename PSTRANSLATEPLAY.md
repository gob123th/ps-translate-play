# PSTranslatePlay

แอป Android ที่อ่านซับภาษาอังกฤษจาก PS5 ผ่าน Remote Play แล้วแปลเป็นภาษาไทย จากนั้นส่งไปแสดงทับเกมบนทีวี Google TV (เช่น TCL) โดยใช้แอป **VI Translator TV**

ต่อยอดจาก [ScolDev/translate-games](https://github.com/ScolDev/translate-games) (AGPL-3.0) ซึ่งสร้างบน chiaki-ng และ CouchSubs ฝั่งทีวีใช้แอป [VI Translator TV](https://github.com/vi-translator/vi-translator-android-tv) (MIT) ฟอนต์ Anuphan ใช้ SIL OFL 1.1

## สิ่งที่เปลี่ยนจากต้นฉบับ

| เรื่อง | ไฟล์ |
|---|---|
| ส่งซับไปทีวี Google TV ผ่านแอป VI Translator TV (จับคู่ด้วยรหัส 6 หลัก) | `tv/VitTv.kt`, `ui/VitTvDialog.kt`, `couchsubs/core/SubtitleServer.kt` (`/tv`, `/tv.json`), `assets/vit-tv.html` |
| **แก้ปัญหาพูดเร็วแล้วซับไม่ขึ้น** (1) ประโยคสั้นที่หายไปก่อนครบจำนวนเฟรมจะยังถูกส่งไปแปล | `core/SubtitleStabilizer.kt` (+ test) |
| (2) ประโยคใหม่ไม่ยกเลิกคำแปลที่ค้างอยู่อีกต่อไป แปลพร้อมกันได้แล้วแสดงตามลำดับ | `ui/MainViewModel.kt` (`presentInOrder`) |
| (3) บนทีวีแสดง 2 บรรทัด: ประโยคก่อนหน้าสีจาง ประโยคล่าสุดตัวใหญ่ และค้างไว้ 1.2 วินาทีหลังซับเกมหายไป | `assets/vit-tv.html` |
| ภาษาไทยเป็นภาษาปลายทางเริ่มต้น และ Claude/Gemini/OpenAI/DeepL แปลเป็นไทยได้ (เดิมรองรับแค่ตุรกี) | `data/AppSettings.kt`, `couchsubs/translation/OnlineTranslators.kt` (`TargetLang`), `translate/GameTranslation.kt` |
| UI ภาษาไทยทั้งแอป | `res/values-th/strings.xml` |
| ธีมใหม่ (น้ำเงิน/กรมท่า) + ฟอนต์ Anuphan | `ui/theme/Theme.kt`, `res/font/` |
| ชื่อแอปและ applicationId | `com.golf.pstranslateplay` |

## Build บน Mac

ต้องมี: Android Studio (Ladybug ขึ้นไป) พร้อม Android SDK + **NDK** และ CMake (ติดตั้งจาก SDK Manager), `protoc` และ Python 3 ที่ลง `protobuf` แล้ว

```bash
brew install protobuf
pip3 install protobuf
cd ~/Sourcecode/PSTranslatePlay
./gradlew testDebugUnitTest assembleDebug
```

ไฟล์ APK จะอยู่ที่ `app/build/outputs/apk/debug/` หรือจะเปิดโฟลเดอร์ใน Android Studio แล้วกด Run ก็ได้

## ทดสอบบน Xiaomi 12 Pro

1. เปิด Developer options โดยแตะ MIUI version 7 ครั้ง จากนั้นเปิด **USB debugging** และ **Install via USB**
2. ต่อ USB แล้วรัน `adb devices` ต้องเห็นเครื่องขึ้นมา
3. ติดตั้งด้วย `adb install -r app/build/outputs/apk/debug/*.apk`
4. ดู log ระหว่างทดสอบด้วย `adb logcat | grep -iE "altyazi|couchsubs|chiaki"`

## ตั้งค่าครั้งแรก

1. **ทีวี TCL:** เปิด Downloader → ใส่รหัส `3156727` → ติดตั้ง VI Translator แล้วเปิดแอป ทีวีจะแสดงรหัส 6 หลัก
   - ถ้าไม่มีเมนูให้แสดงทับแอปอื่น ใช้คำสั่ง `adb connect <IP ทีวี>` แล้วตามด้วย `adb shell appops set app.vitranslator.tv SYSTEM_ALERT_WINDOW allow`
2. **มือถือ:** ตั้งค่า → ทีวี → **เชื่อม Google TV (VI Translator)** → เลือกทีวี → ใส่รหัส → เชื่อมต่อ
3. **การแปล:** ตั้งค่า → ตัวแปลออนไลน์ → เลือก Claude หรือ Gemini แล้วใส่ API key (คุณภาพภาษาไทยดีกว่าแบบออฟไลน์มาก)
4. **PS5:** เพิ่ม PS5 → ล็อกอิน PSN → ใส่รหัส 8 หลักจาก ตั้งค่า › ระบบ › Remote Play › เชื่อมโยงอุปกรณ์
5. ลากกรอบสีเหลืองให้คลุมตำแหน่งซับของเกม ตั้งซับในเกมให้ใหญ่สุดและเปิดพื้นหลังซับ

## หมายเหตุ

- License รวมเป็น **AGPL-3.0** เพราะลิงก์กับ chiaki-ng ใช้เองได้ไม่มีปัญหา แต่ถ้าแจกจ่ายต้องเปิดซอร์สด้วย
- ชุดแปลเกมของ CouchSubs มีเฉพาะภาษาตุรกี ภาษาไทยจึงต้องใช้ตัวแปลออนไลน์หรือ ML Kit
- พอร์ต: มือถือใช้ 8787 (หน้า overlay + SSE) ทีวีใช้ 8792 (ตอนจับคู่)
