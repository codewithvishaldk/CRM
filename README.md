# CRM Phone (Android)

Replaces MacroDroid for the Vaidhya CRM. Agent only logs in with the CRM username and password; the app then asks for its permissions step by step.

## APK banane ka tarika (GitHub)
1. GitHub par naya private repo banao, is folder ki saari files (`.github` folder samet) upload karo.
2. **Actions** tab mein "Build APK" chalega (ya Run workflow). 3-5 minute.
3. Run ke andar **Artifacts > CrmPhone-APK** download karo, zip kholo, `app-debug.apk` phone mein install karo.

Server ka address `Prefs.kt` mein `DEFAULT_BASE` hai (abhi https://vaidhya.vikshadevs.in).
