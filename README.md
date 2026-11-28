# CRM Phone (Android)

Leads list, search, one-tap CRM calls, live call status (ringing / connected / who picked up), disposition after every call.

## APK banane ka tarika (GitHub)
1. GitHub par naya private repo banao, is folder ki saari files (`.github` folder samet) upload karo.
2. **Actions** tab mein "Build APK" chalega (ya Run workflow). 3-5 minute.
3. Run ke andar **Artifacts > CrmPhone-APK** download karo, zip kholo, `app-debug.apk` phone mein install karo.

## Pehli baar phone mein
Login karo. App khud poochhegi: Phone/Call log/Calls permission, **default Phone app** (zaroori: sirf tabhi "customer ne uthaya" sahi pata chalta hai), Battery Allow.

Server ka address `Prefs.kt` mein `DEFAULT_BASE` hai.
