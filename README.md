# CRM Phone (Android)

Leads list, search, one-tap CRM calls, live call status (ringing / connected / who picked up), disposition after every call.

## APK banane ka tarika (GitHub)
1. GitHub par naya private repo banao, is folder ki saari files (`.github` folder samet) upload karo.
2. **Actions** tab mein "Build APK" chalega (ya Run workflow). 3-5 minute.
3. Run ke andar **Artifacts > CrmPhone-APK** download karo, zip kholo, `app-debug.apk` phone mein install karo.

## Pehli baar phone mein
Login karo. App khud poochhegi: Phone/Call log/Calls permission, **default Phone app** (zaroori: sirf tabhi "customer ne uthaya" sahi pata chalta hai), Battery Allow.

Server ka address `Prefs.kt` mein `DEFAULT_BASE` hai.

## v2.2: call recording + "call is on" notification
- **Har call record hoti hai** (dial karte hi, ring ke saath, hang-up tak) aur call khatam hote hi server par upload ho jaati hai. Admin panel > **Recordings** mein sunte hain.
- Pehle phone ki line (VOICE_CALL) try hoti hai. Android 10+ par normal app ko line nahi milti, isliye 5 second silent mile to **microphone** par switch hota hai aur call **speaker** par chali jaati hai (taaki customer ki awaaz bhi record ho). Settings (Me tab) mein "Speaker on while recording" se ye band kar sakte ho (tab sirf agent ki awaaz record hogi).
- Upload chhote tukdon mein hota hai, kabhi bhi call ke dauran nahi (call quality par asar nahi), net na ho to baad mein khud ho jaata hai. Me tab mein "Recordings waiting to upload" dikhta hai.
- Call chalte waqt notification bar mein **"call is on"** (naam, timer, Recording, Hang up button) rehta hai, app band ho tab bhi.
- Pehli baar microphone permission dena zaroori hai (app khud poochhegi).
